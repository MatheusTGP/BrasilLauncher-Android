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

void bigcore_set_affinity(void) {
    char path_buffer[PATH_MAX];
    char freq_buffer[FREQ_MAX];
    unsigned long max_freq = 0;
    unsigned int big_core_id = 0;
    int found = 0;

    // Varre todos os núcleos configurados: um núcleo desligado (hotplug) ou sem cpufreq
    // não pode encerrar a busca, senão os núcleos grandes, que costumam ser os últimos, ficam de fora.
    long core_count = sysconf(_SC_NPROCESSORS_CONF);
    if(core_count <= 0) core_count = 1;
    if(core_count > CPU_SETSIZE) core_count = CPU_SETSIZE;

    for(unsigned int core = 0; core < (unsigned int) core_count; core++) {
        bigcore_format_cpu_path(path_buffer, core);
        int corefreqfd = open(path_buffer, O_RDONLY);
        if(corefreqfd == -1) continue;
        ssize_t read_count = read(corefreqfd, freq_buffer, FREQ_MAX - 1);
        close(corefreqfd);
        if(read_count <= 0) continue;
        freq_buffer[read_count] = 0;
        unsigned long core_freq = strtoul(freq_buffer, NULL, 10);
        if(core_freq >= max_freq) {
            max_freq = core_freq;
            big_core_id = core;
            found = 1;
        }
    }

    if(!found) {
        printf("bigcore: no cpufreq info found on %ld cores, keeping default affinity\n", core_count);
        return;
    }

    printf("bigcore: big CPU number is %u, frequency %lu kHz\n", big_core_id, max_freq);
    cpu_set_t bigcore_affinity_set;
    CPU_ZERO(&bigcore_affinity_set);
    CPU_SET(big_core_id, &bigcore_affinity_set);
    if(sched_setaffinity(0, sizeof(bigcore_affinity_set), &bigcore_affinity_set) != 0) {
        printf("bigcore: setting affinity failed: %s\n", strerror(errno));
    }else{
        printf("bigcore: forced current thread onto big core\n");
    }
}
