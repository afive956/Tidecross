#!/usr/bin/env python3
"""Compile the module and run the host-JVM pure logic tests.

Needs only a JDK, android.jar and the compile-only libxposed classes.jar already
used by the normal build. No device, no network and no APK packaging is involved.

Output defaults to app/build/tests. Set TIDECROSS_OUT_DIR to redirect all build
outputs to another directory (for example when javac cannot write to the checkout
drive); the tests then go to <TIDECROSS_OUT_DIR>/tests.
"""
import os
import shutil
import subprocess
import sys
from pathlib import Path


def find_java(tool: str):
    home = os.environ.get("JAVA_HOME")
    if home:
        candidate = Path(home) / "bin" / (tool + (".exe" if os.name == "nt" else ""))
        if candidate.is_file():
            return str(candidate)
    return shutil.which(tool)


def main() -> int:
    module = Path(__file__).resolve().parents[1]
    workspace = module.parents[1]
    javac = find_java("javac")
    java = find_java("java")
    if not javac or not java:
        print("JDK not found; set JAVA_HOME", file=sys.stderr)
        return 2

    android_home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    jars = []
    if android_home:
        for api in ("android-37.0", "android-37", "android-36", "android-35", "android-34"):
            jars.append(Path(android_home) / "platforms" / api / "android.jar")
    for api in ("android-37.0", "android-37", "android-36", "android-35", "android-34"):
        jars.append(workspace / ".toolchain" / "android-sdk" / "platforms" / api / "android.jar")
    android_jar = next((p for p in jars if p.is_file()), None)
    if android_jar is None:
        print("android.jar not found; set ANDROID_HOME", file=sys.stderr)
        return 2

    api_jar = None
    for rel in ("libs/classes.jar", "libs/libxposed/api-101.0.1/classes.jar"):
        candidate = module / rel
        if candidate.is_file():
            api_jar = candidate
            break
    if api_jar is None:
        print("libxposed compile-only classes.jar not found under libs/", file=sys.stderr)
        return 2

    sources = sorted(str(p) for p in (module / "src").rglob("*.java"))
    sources += sorted(str(p) for p in (module / "tests").rglob("*.java"))
    out_override = os.environ.get("TIDECROSS_OUT_DIR")
    out = Path(out_override) / "tests" if out_override else module / "build" / "tests"
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    classpath_items = [str(android_jar), str(api_jar)]
    service_candidates = (
        module / "libs" / "libxposed" / "service-101.0.0" / "classes.jar",
        module / "libs" / "service-classes.jar",
    )
    interface_candidates = (
        module / "libs" / "libxposed" / "interface-101.0.0" / "classes.jar",
        module / "libs" / "interface-classes.jar",
    )
    service_jar = next((p for p in service_candidates if p.is_file()), None)
    interface_jar = next((p for p in interface_candidates if p.is_file()), None)
    if service_jar is None or interface_jar is None:
        print("libxposed service/interface classes.jar not found under libs/; "
              "run app/build.ps1 once to fetch them from Maven Central.", file=sys.stderr)
        return 2
    classpath_items.append(str(service_jar))
    classpath_items.append(str(interface_jar))
    classpath = os.pathsep.join(classpath_items)
    print("Compiling %d sources for host tests..." % len(sources))
    compile_cmd = [
        javac, "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:-options",
        "-classpath", classpath, "-d", str(out),
    ] + sources
    result = subprocess.run(compile_cmd)
    if result.returncode != 0:
        return result.returncode

    run_classpath = os.pathsep.join([str(out), str(android_jar)])
    return subprocess.run([
        java, "-cp", run_classpath, "org.oppobridge.diagnostic.PureLogicTest",
    ]).returncode


if __name__ == "__main__":
    sys.exit(main())
