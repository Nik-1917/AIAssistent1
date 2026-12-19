"""Run Vulkan cache fault tests or a fresh-process Q8_0 benchmark on one Android target."""
import argparse
import json
import os
from pathlib import Path
import platform
import re
import shutil
import statistics
import subprocess
import tempfile
import uuid


ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build" / "vulkan-cache-validation"
PACKAGE = "com.example.aiassistent1"
TEST = PACKAGE + ".data.engine.VulkanStartupCacheInstrumentedTest"
TARGETS = {"arm64-v8a": "aarch64-linux-android", "armeabi-v7a": "armv7a-linux-androideabi",
           "x86": "i686-linux-android", "x86_64": "x86_64-linux-android"}


def output(command, timeout=120):
    result = subprocess.run(command, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", errors="replace", timeout=timeout)
    if result.returncode:
        raise RuntimeError(f"{command[0]} exited with {result.returncode}\n{result.stdout.rstrip()}")
    return result.stdout.strip()


def run_faults(adb, sdk):
    abi = output([*adb, "shell", "getprop", "ro.product.cpu.abi"])
    target = TARGETS[abi]
    gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    ndk = re.search(r'ndkVersion = "([^"]+)"', gradle).group(1)
    host = {"Windows": "windows-x86_64", "Darwin": "darwin-x86_64", "Linux": "linux-x86_64"}[platform.system()]
    clang = sdk / "ndk" / ndk / "toolchains/llvm/prebuilt" / host / "bin" / ("clang++.exe" if os.name == "nt" else "clang++")
    gpu = ROOT / "app/src/main/cpp/gpu/vulkan"
    deps = ROOT / "build/llama-gpu"
    remote = "/data/local/tmp/assistant-vk-cache-" + uuid.uuid4().hex
    with tempfile.TemporaryDirectory(dir=OUT) as tmp:
        binary = Path(tmp) / "vulkan-cache-test"
        output([clang, "--target=" + target + "30", "-std=c++17", "-O2", "-UNDEBUG", "-static-libstdc++",
                f'-DASSISTANT_VULKAN_ABI="{abi}"', "-I" + str(gpu),
                "-I" + str(deps / "src-assistant_vulkan-17f8ff30/include"),
                "-I" + str(deps / "src-assistant_ggml-e30caabc/examples/gguf-hash/deps/xxhash"),
                gpu / "startup_cache.cpp", ROOT / "app/src/test/cpp/vulkan_cache_test.cpp",
                "-Wl,--wrap=write,--wrap=statvfs", "-llog", "-o", binary])
        output([*adb, "push", str(binary), remote])
        try:
            output([*adb, "shell", "chmod", "700", remote])
            print(output([*adb, "shell", remote]))
        finally:
            output([*adb, "shell", "rm", "-f", remote])


def run_model(adb, model, path):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*\.gguf", model):
        raise ValueError("Use the GGUF filename in the app's external files/models directory")
    fixture = "q8_" + uuid.uuid4().hex[:12]
    report = {"fixture": fixture, "model": model, "runs": []}
    if path.exists():
        raise FileExistsError(path)
    path.parent.mkdir(parents=True, exist_ok=True)

    def save():
        path.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    device_model = f"/sdcard/Android/data/{PACKAGE}/files/models/{model}"
    report["modelSha256"] = output([*adb, "shell", "sha256sum", device_model], timeout=300).split()[0]
    for key in ("ro.build.version.sdk", "ro.build.fingerprint", "ro.product.cpu.abi"):
        report[key] = output([*adb, "shell", "getprop", key])
    seen_pids = set()
    stages = ["disabled", "create"] + ["warm", "disabled"] * 4 + ["warm", "damage", "warm", "revision", "unavailable"]
    try:
        for index, stage in enumerate(stages):
            print(f"{index + 1}/{len(stages)}  {stage}", flush=True)
            instrument = output([*adb, "shell", "am", "instrument", "-w", "-r", "-e", "class", TEST,
                                 "-e", "vulkanCacheFixture", fixture, "-e", "gpuModel", model, "-e", "cacheStage", stage,
                                 PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner"], timeout=600)
            match = re.search(r"^INSTRUMENTATION_RESULT: vulkanCacheReport=(.+)$", instrument, re.MULTILINE)
            if not match or "OK (1 test)" not in instrument:
                raise RuntimeError(instrument)
            run = json.loads(match.group(1))
            if run["pid"] in seen_pids:
                raise RuntimeError("Repeated process ID, cannot treat the sample as a new process")
            seen_pids.add(run["pid"])
            log = output([*adb, "logcat", "-d", "--pid=" + str(run["pid"]), "-s", "AssistantVulkanCache:I"])
            phases = re.search(r"startup weights_ms=([\d.]+) context_ms=([\d.]+) verification_ms=([\d.]+) checkpoint_ms=([\d.]+)", log)
            if not phases:
                raise RuntimeError(f"Missing startup phase timings for PID {run['pid']}")
            run.update(zip(("modelLoadMs", "contextMs", "verificationMs", "checkpointMs"), map(float, phases.groups())))
            run["phase"] = "faults" if index >= stages.index("damage") else "timing"
            report["runs"].append(run)
            save()
        report["median"] = {}
        for stage in ("disabled", "warm"):
            runs = [r for r in report["runs"] if r["stage"] == stage and r["phase"] == "timing"]
            report["median"][stage] = {metric: statistics.median(r[metric] for r in runs)
                                       for metric in ("nativeMs", "loadPipelineMs")}
            report["median"][stage]["firstTokenMs"] = statistics.median(r["generations"][0]["firstTokenMs"] for r in runs)
        # run-as is available on the debug APK. Remove only the fixture created by this run.
        output([*adb, "shell", "run-as", PACKAGE, "rm", "-r", f"cache/vulkan-test-{fixture}"])
        report["passed"] = True
    except (RuntimeError, subprocess.SubprocessError) as exc:
        report.update(passed=False, error=str(exc))
        raise
    finally:
        save()
        print(path)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="ADB serial for this run")
    parser.add_argument("--sdk", type=Path, help="Android SDK, defaults to the SDK containing adb")
    sub = parser.add_subparsers(dest="test", required=True)
    sub.add_parser("faults")
    bench = sub.add_parser("model")
    bench.add_argument("--model", default="calendar-assistant-v12.67-Qwen3-0.6B-Q8_0.gguf")
    bench.add_argument("--report", type=Path)
    args = parser.parse_args()
    adb_name = "adb.exe" if os.name == "nt" else "adb"
    adb_file = args.sdk / "platform-tools" / adb_name if args.sdk else shutil.which(adb_name)
    if not adb_file:
        parser.error("Set --sdk or make adb available on PATH")
    adb_file = Path(adb_file).resolve()
    adb = [adb_file, "-s", args.serial]
    OUT.mkdir(parents=True, exist_ok=True)
    if args.test == "faults":
        run_faults(adb, args.sdk or adb_file.parents[1])
    else:
        run_model(adb, args.model, args.report or OUT / ("q8-" + uuid.uuid4().hex[:12] + ".json"))
