//
// Created by maks on 19.06.2023.
//

#define _GNU_SOURCE // we are GNU GPLv3

#include <linux/limits.h>
#include <unistd.h>
#include <stdio.h>
#include <fcntl.h>
#include <stdlib.h>
#include <sched.h>
#include <string.h>
#include <errno.h>

#include "bigcoreaffinity.h"

#define FREQ_MAX 256
static void bigcore_format_cpu_path(char* buffer, unsigned int cpu_core) {
    snprintf(buffer, PATH_MAX, "/sys/devices/system/cpu/cpu%u/cpufreq/cpuinfo_max_freq", cpu_core);
}

/* Menos que isso de núcleos grandes e não prende nada: as threads criadas depois pela thread que chamou (trabalhadores
 * do Minecraft, construtores de chunk, som, glthread do Mesa) herdam a máscara, e com 1 ou 2 núcleos o jogo inteiro
 * ficaria espremido neles. */
#define BIGCORE_MIN_CORES 4

void bigcore_set_affinity(void) {
    char path_buffer[PATH_MAX];
    char freq_buffer[FREQ_MAX];
    static unsigned long core_freq[CPU_SETSIZE];
    unsigned long max_freq = 0;
    unsigned long min_freq = (unsigned long) -1;
    int found = 0;

    // Varre todos os núcleos configurados: um núcleo desligado (hotplug) ou sem cpufreq
    // não pode encerrar a busca, senão os núcleos grandes, que costumam ser os últimos, ficam de fora.
    long core_count = sysconf(_SC_NPROCESSORS_CONF);
    if(core_count <= 0) core_count = 1;
    if(core_count > CPU_SETSIZE) core_count = CPU_SETSIZE;

    for(unsigned int core = 0; core < (unsigned int) core_count; core++) {
        core_freq[core] = 0;
        bigcore_format_cpu_path(path_buffer, core);
        int corefreqfd = open(path_buffer, O_RDONLY);
        if(corefreqfd == -1) continue;
        ssize_t read_count = read(corefreqfd, freq_buffer, FREQ_MAX - 1);
        close(corefreqfd);
        if(read_count <= 0) continue;
        freq_buffer[read_count] = 0;
        unsigned long freq = strtoul(freq_buffer, NULL, 10);
        if(freq == 0) continue;
        core_freq[core] = freq;
        if(freq > max_freq) max_freq = freq;
        if(freq < min_freq) min_freq = freq;
        found = 1;
    }

    if(!found || max_freq == min_freq) {
        printf("bigcore: no big.LITTLE layout found on %ld cores, keeping default affinity\n", core_count);
        return;
    }

    // Antes prendia em UM núcleo (o mais rápido). Como as threads filhas herdam a máscara, o jogo todo rodava num
    // núcleo só (nenhum outro launcher chega a ativar esta opção). Agora só tira os núcleos pequenos (os de menor
    // frequência máxima) e deixa o resto livre para o escalonador.
    cpu_set_t bigcore_affinity_set;
    CPU_ZERO(&bigcore_affinity_set);
    int selected = 0;
    for(unsigned int core = 0; core < (unsigned int) core_count; core++) {
        if(core_freq[core] > min_freq) {
            CPU_SET(core, &bigcore_affinity_set);
            selected++;
        }
    }

    if(selected < BIGCORE_MIN_CORES) {
        printf("bigcore: only %d big cores (max %lu kHz), keeping default affinity\n", selected, max_freq);
        return;
    }

    printf("bigcore: using %d big cores (little cores at %lu kHz excluded)\n", selected, min_freq);
    if(sched_setaffinity(0, sizeof(bigcore_affinity_set), &bigcore_affinity_set) != 0) {
        printf("bigcore: setting affinity failed: %s\n", strerror(errno));
    }else{
        printf("bigcore: forced current thread onto big cores\n");
    }
}
