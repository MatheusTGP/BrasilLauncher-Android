#!/bin/bash
# Kopper Zink no Android para o Mesa 26.3.1 (detalhes no kopper-26.3.1.py)
set -euo pipefail
python3 /patches/kopper-26.3.1.py
# Sem -Dplatforms=android completo não há libcutils para o atrace (igual ao OSMesa)
sed -i 's/^#elif DETECT_OS_ANDROID \&\& !defined(__cplusplus)$/#elif DETECT_OS_ANDROID \&\& !defined(__cplusplus) \&\& defined(MESA_USE_ATRACE)/' src/util/perf/cpu_trace.h || true
