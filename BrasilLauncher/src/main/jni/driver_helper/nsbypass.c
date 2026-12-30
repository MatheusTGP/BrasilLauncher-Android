//
// Created by maks on 05.06.2023.
// Modifiled by Vera-Firefly on 17.01.2025.
//
#include "nsbypass.h"
#include <dlfcn.h>
#include <android/dlext.h>
#include <android/log.h>
#include <sys/mman.h>
#include <string.h>
#include <stdio.h>
#include <linux/limits.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <elf.h>

#define OP_MS 0b11111100000000000000000000000000
#define BL_OP 0b10010100000000000000000000000000
#define BL_IM 0b00000011111111111111111111111111
#define SYSTEM_LIB_DIR "/system/lib64"
// Em alguns aparelhos as dependências do driver Vulkan (Turnip/PanVK) ficam em /system_ext (como no ZalithLauncher2, 946dd6ae8)
#define DRIVER_SEARCH_PATH SYSTEM_LIB_DIR ":/system_ext/lib64"
#define ELF_EHDR Elf64_Ehdr
#define ELF_SHDR Elf64_Shdr
#define ELF_HALF Elf64_Half
#define ELF_XWORD Elf64_Xword
#define ELF_DYN Elf64_Dyn

typedef void* (*loader_dlopen_t)(const char* filename, int flags, const void* caller_addr);
typedef struct android_namespace_t* (*ld_android_create_namespace_t)(
    const char* name, const char* ld_library_path, const char* default_library_path, uint64_t type,
    const char* permitted_when_isolated_path, struct android_namespace_t* parent, const void* caller_addr);
typedef void* (*ld_android_link_namespaces_t)(struct android_namespace_t* namespace_from,
                                              struct android_namespace_t* namespace_to,
                                              const char* shared_libs_sonames);

static ld_android_create_namespace_t android_create_namespace = NULL;
static struct android_namespace_t* driver_namespace = NULL;

bool patch_elf_soname(int patchfd, int realfd, uint16_t patchid);

static struct android_namespace_t* create_namespace_local(
    const char* name, const char* ld_library_path, const char* default_library_path, uint64_t type,
    const char* permitted_when_isolated_path, struct android_namespace_t* parent) {
    void* caller = __builtin_return_address(0);
    return android_create_namespace(name, ld_library_path, default_library_path, type,
                                     permitted_when_isolated_path, parent, caller);
}

static void* find_branch_label(void* func_start) {
    long page_size = sysconf(_SC_PAGESIZE);
    // round down the pointer to get the start of the function's page
    void* func_page_start = (void*)(((uintptr_t)func_start) & ~(page_size-1));
    // remap to r-x to bypass "execute only" protections on MIUI
    mprotect(func_page_start, page_size, PROT_READ | PROT_EXEC);
    uint32_t* bl_addr = func_start;
    // search for the "branch to label" opcode
    while((*bl_addr & OP_MS) != BL_OP) {
        bl_addr++; // walk through memory until we find it or die
    }
    // offset the address to find where the "branch to label" instrunction
    // points to.
    return ((char*)bl_addr) + (*bl_addr & BL_IM) * 4;
}

bool linker_ns_load(const char* lib_search_path) {
    long page_size = sysconf(_SC_PAGESIZE);
#ifdef ADRENO_POSSIBLE
    loader_dlopen_t loader_dlopen = find_branch_label(&dlopen);
    // reprotecting the functions removes protection from indirect jumps
    mprotect(loader_dlopen, page_size, PROT_WRITE | PROT_READ | PROT_EXEC);

    void* ld_android_handle = loader_dlopen("ld-android.so", RTLD_LAZY, &dlopen);
    if (!ld_android_handle)
        return false;

    android_create_namespace = dlsym(ld_android_handle, "__loader_android_create_namespace");
    ld_android_link_namespaces_t android_link_namespaces = dlsym(ld_android_handle, "__loader_android_link_namespaces");
    if (!android_create_namespace || !android_link_namespaces)
    {
        dlclose(ld_android_handle);
        return false;
    }

    char full_path[sizeof(DRIVER_SEARCH_PATH) + strlen(lib_search_path) + 1];
    snprintf(full_path, sizeof(full_path), "%s:%s", DRIVER_SEARCH_PATH, lib_search_path);

    driver_namespace = create_namespace_local("driver_namespace", full_path, full_path, 3, 
                                              "/system/:/data/:/vendor/:/apex/:/system_ext", NULL);

    android_link_namespaces(driver_namespace, NULL, "ld-android.so");
    android_link_namespaces(driver_namespace, NULL, "libnativeloader.so");
    android_link_namespaces(driver_namespace, NULL, "libnativeloader_lazy.so");

    dlclose(ld_android_handle);
    return true;
#else
    return false;
#endif
}

void* linker_ns_dlopen(const char* name, int flag) {
#ifdef ADRENO_POSSIBLE
    android_dlextinfo dlextinfo = {
        .flags = ANDROID_DLEXT_USE_NAMESPACE,
        .library_namespace = driver_namespace
    };
    return android_dlopen_ext(name, flag, &dlextinfo);
#else
    return NULL;
#endif
}

void* linker_ns_dlopen_unique(const char* tmpdir, const char* name, int flags) {
#ifdef ADRENO_POSSIBLE
    char pathbuf[PATH_MAX];
    static uint16_t patch_id;
    int patch_fd, real_fd;
    snprintf(pathbuf, PATH_MAX, "%s/%d_p.so", tmpdir, patch_id);
    patch_fd = open(pathbuf, O_CREAT | O_RDWR, S_IRUSR | S_IWUSR);
    if (patch_fd == -1) return NULL;
    snprintf(pathbuf, PATH_MAX, "%s/%s", SYSTEM_LIB_DIR, name);
    real_fd = open(pathbuf, O_RDONLY);
    if (real_fd == -1)
    {
        close(patch_fd);
        return NULL;
    }

    // O fd original é fechado aqui, em todos os caminhos: patch_elf_soname() o fechava só no sucesso e este bloco
    // fechava de novo na falha (close duplo de um fd que outra thread pode já ter reaproveitado).
    bool patched = patch_elf_soname(patch_fd, real_fd, patch_id);
    close(real_fd);
    if (!patched) {
        close(patch_fd);
        return NULL;
    }
    // Sem o incremento o "unique" nunca era único: toda biblioteca recebia o mesmo SONAME "000".
    patch_id++;

    android_dlextinfo extinfo = {
        .flags = ANDROID_DLEXT_USE_NAMESPACE | ANDROID_DLEXT_USE_LIBRARY_FD,
        .library_fd = patch_fd,
        .library_namespace = driver_namespace
    };
    snprintf(pathbuf, PATH_MAX, "/proc/self/fd/%d", patch_fd);
    return android_dlopen_ext(pathbuf, flags, &extinfo);
#else
    return NULL;
#endif
}

bool patch_elf_soname(int patchfd, int realfd, uint16_t patchid) {
    struct stat realstat;
    if (fstat(realfd, &realstat))
        return false;

    if (ftruncate64(patchfd, realstat.st_size) == -1)
        return false;

    // mmap() falho devolve MAP_FAILED, não NULL: o teste antigo deixava passar e o read() escrevia em (void*)-1.
    char* target = mmap(NULL, realstat.st_size, PROT_READ | PROT_WRITE, MAP_SHARED, patchfd, 0);
    if (target == MAP_FAILED)
        return false;

    // read() pode devolver menos do que o pedido; lê em laço até completar o arquivo.
    off_t done = 0;
    while (done < realstat.st_size)
    {
        ssize_t n = read(realfd, target + done, realstat.st_size - done);
        if (n <= 0)
        {
            munmap(target, realstat.st_size);
            return false;
        }
        done += n;
    }

    ELF_EHDR *ehdr = (ELF_EHDR*)target;
    ELF_SHDR *shdr = (ELF_SHDR*)(target + ehdr->e_shoff);
    for (ELF_HALF i = 0; i < ehdr->e_shnum; i++)
    {
        ELF_SHDR *hdr = &shdr[i];
        if (hdr->sh_type == SHT_DYNAMIC) {
            char* strtab = target + shdr[hdr->sh_link].sh_offset;
            ELF_DYN *dynEntries = (ELF_DYN*)(target + hdr->sh_offset);
            for (ELF_XWORD k = 0; k < (hdr->sh_size / hdr->sh_entsize);k++)
            {
                ELF_DYN* dynEntry = &dynEntries[k];
                if (dynEntry->d_tag == DT_SONAME)
                {
                    char* soname = strtab + dynEntry->d_un.d_val;
                    char sprb[4];
                    snprintf(sprb, 4, "%03x", patchid);
                    memcpy(soname, sprb, 3);
                    munmap(target, realstat.st_size);
                    return true;
                }
            }
        }
    }
    munmap(target, realstat.st_size); // sem SONAME no ELF: o mapeamento ficava vazado
    return false;
}