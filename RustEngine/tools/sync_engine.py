#!/usr/bin/env python3
"""Coloca no módulo RustEngine o que o motor Rust precisa em tempo de execução.

O motor (Starling, MIT) é uma biblioteca nativa; ela não é versionada neste repositório. Duas formas de obtê-la:

  --from-apk <starling.apk>   extrai de um APK do Starling que você já tem (lib/<abi>/*.so e assets/);
  --starling <checkout>       compila a partir de um clone de https://github.com/starling-client/starling
                              (branch "starling"): precisa de Rust + cargo-ndk, NDK r28c, JDK 25 e Python 3.10+.

Resultado:
  RustEngine/src/main/jniLibs/<abi>/libhorizon_android.so
                                    libstarling_java.so, libstarling_javac.so, libc++_shared.so
  RustEngine/src/main/assets/       prepare-kit.zip, lowbudget.zip, StarlingVisuals.zip, diagnostic-fonts/

Exemplos:
  python RustEngine/tools/sync_engine.py --from-apk starling-0.8.0-arm64-v8a.apk
  python RustEngine/tools/sync_engine.py --starling C:/dev/starling --profile release
"""
import argparse
import importlib.util
import os
import shutil
import sys
import zipfile
from pathlib import Path

MODULE = Path(__file__).resolve().parents[1]
JNI_LIBS = MODULE / "src" / "main" / "jniLibs"
ASSETS = MODULE / "src" / "main" / "assets"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
# Só estas bibliotecas fazem parte do motor; o resto do APK do Starling é irrelevante aqui.
LIBRARIES = ("libhorizon_android.so", "libstarling_java.so", "libstarling_javac.so", "libc++_shared.so")


def reset_assets():
    shutil.rmtree(ASSETS, ignore_errors=True)
    ASSETS.mkdir(parents=True)


def from_apk(apk: Path):
    if not apk.is_file():
        sys.exit(f"sync_engine: {apk} não existe")
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        abis = sorted({n.split("/")[1] for n in names if n.startswith("lib/") and n.count("/") == 2})
        if not any(n.endswith("/libhorizon_android.so") for n in names):
            sys.exit("sync_engine: este APK não tem libhorizon_android.so (é mesmo um APK do Starling?)")
        reset_assets()
        for abi in abis:
            target = JNI_LIBS / abi
            shutil.rmtree(target, ignore_errors=True)
            target.mkdir(parents=True)
            for lib in LIBRARIES:
                entry = f"lib/{abi}/{lib}"
                if entry in names:
                    (target / lib).write_bytes(z.read(entry))
                    print(f"  {entry}")
        for n in names:
            if n.startswith("assets/") and not n.endswith("/"):
                out = ASSETS / n[len("assets/"):]
                out.parent.mkdir(parents=True, exist_ok=True)
                out.write_bytes(z.read(n))
        print(f"assets: {sum(1 for _ in ASSETS.rglob('*') if _.is_file())} arquivos")


def from_source(root: Path, profile: str, abi: str):
    script = root / "packaging" / "android" / "build_apk.py"
    if not script.is_file():
        sys.exit(f"sync_engine: {script} não existe (use um clone do Starling)")
    sys.path.insert(0, str(script.parent))
    spec = importlib.util.spec_from_file_location("starling_build_apk", script)
    b = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(b)

    sdk = b.sdk_dir()
    ndk = Path(os.environ.get("ANDROID_NDK_HOME") or sdk / "ndk" / b.NDK)
    if not ndk.exists():
        sys.exit(f"sync_engine: NDK {b.NDK} não encontrado em {ndk} (ou defina ANDROID_NDK_HOME)")

    b.build_library(profile, ndk, sdk, abi)
    triple = b.TARGETS[abi][0]
    built = b.ROOT / "target" / triple / ("debug" if profile == "dev" else profile) / f"lib{b.LIBRARY}.so"
    out = b.ROOT / "target" / "android"
    out.mkdir(parents=True, exist_ok=True)
    library = out / f"lib{b.LIBRARY}.so"
    b.run(b.ndk_tool(ndk, "llvm-strip"), "--strip-unneeded", "-o", library, built)

    libraries = b.build_launchers(ndk, out, abi)
    libraries[library.name] = library
    assets = b.assets(out)

    target = JNI_LIBS / abi
    shutil.rmtree(target, ignore_errors=True)
    target.mkdir(parents=True)
    for name, path in libraries.items():
        shutil.copyfile(path, target / name)
        print(f"  lib/{abi}/{name}")
    reset_assets()
    shutil.copytree(assets, ASSETS, dirs_exist_ok=True)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    g = p.add_mutually_exclusive_group(required=True)
    g.add_argument("--from-apk", type=Path)
    g.add_argument("--starling", type=Path, help="clone do repositório do Starling")
    p.add_argument("--profile", default="release", help="perfil do cargo (padrão: release)")
    p.add_argument("--abi", default="arm64-v8a", choices=ABIS)
    a = p.parse_args()
    if a.from_apk:
        from_apk(a.from_apk)
    else:
        from_source(a.starling.resolve(), a.profile, a.abi)
    print("Pronto. Compile o app (gradlew :BrasilLauncher:assembleDebug).")


if __name__ == "__main__":
    main()
