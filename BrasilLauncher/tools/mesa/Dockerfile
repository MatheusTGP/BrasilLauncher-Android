FROM ubuntu:24.04
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
    ca-certificates curl unzip xz-utils git patch pkg-config \
    python3 python3-venv python3-pip python3-mako python3-yaml python3-packaging python3-ply \
    ninja-build flex bison glslang-tools cmake file binutils \
 && rm -rf /var/lib/apt/lists/*
# meson recente (o do Ubuntu 24.04 é velho para o Mesa 26)
RUN python3 -m venv /opt/venv && /opt/venv/bin/pip install --no-cache-dir "meson==1.6.1" mako pyyaml packaging ply
ENV PATH=/opt/venv/bin:$PATH
RUN curl -fL -o /tmp/ndk.zip https://dl.google.com/android/repository/android-ndk-r27d-linux.zip \
 && unzip -q /tmp/ndk.zip -d /opt && rm /tmp/ndk.zip
ENV NDK=/opt/android-ndk-r27d
WORKDIR /work
