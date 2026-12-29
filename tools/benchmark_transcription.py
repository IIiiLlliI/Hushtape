# 在连接的设备上比较 Tiny 和 Base 的独立探针脚本。用固定输入、交错次序及设备热状态记录使结果可复核。

"""Compare verified Tiny/Base on the connected phone, refusing concurrent Hushtape jobs."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
LAB = ROOT / ".gradle/model-lab"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--adb", required=True)
parser.add_argument("--serial", required=True)
args = parser.parse_args()


def adb(*commands):
    return subprocess.run(
        [args.adb, "-s", args.serial, *commands],
        check=True,
        capture_output=True,
        text=True,
        encoding="utf-8",
    ).stdout


# 推送并运行探针前确认设备上没有活跃的 Hushtape 服务，减少转写或录音抢占 CPU 干扰测量。
# 录音和转写服务运行期间跳过基准测试，避免设备负载干扰比较。
services = adb("shell", "dumpsys activity services com.example.hushtape")
if "ServiceRecord" in services:
    raise SystemExit(
        "Hushtape service is active; finish recording/transcription before benchmarking."
    )
remote = "/data/local/tmp/hushtape-benchmark"
adb("shell", "mkdir -p " + remote)
files = [
    LAB / "app-native/hushtape_model_probe",
    LAB / "sample.pcm",
    LAB / "tiny.bin",
    LAB / "base.bin",
]
files += list((ROOT / ".gradle/offline-bundle/jniLibs/arm64-v8a").glob("*.so"))
for file in files:
    adb("push", str(file), remote + "/" + file.name)
adb("shell", "chmod 700 " + remote + "/hushtape_model_probe")


# 参考文本与推理结果采用同一字符过滤规则，再计算编辑距离。
def characters(text):
    return "".join(re.findall(r"[\u4e00-\u9fffA-Za-z0-9]", text)).lower()


# 动态规划仅保留上一行。相邻三个候选分别代表插入、删除、替换，等字时替换代价为零。
def edit_distance(a, b):
    row = list(range(len(b) + 1))
    # 逐行更新动态规划结果，只保留相邻两行的距离。
    for i, left in enumerate(a, 1):
        next_row = [i]
        for j, right in enumerate(b, 1):
            next_row.append(min(next_row[-1] + 1, row[j] + 1, row[j - 1] + (left != right)))
        row = next_row
    return row[-1]


reference = "".join(
    line.split("\t", 4)[4]
    for line in (LAB / "sample.tsv").read_text(encoding="utf-8").splitlines()
    if line.strip()
)
results = []
# 按 A、B、B、A 的顺序重复试跑，避免两款模型始终固定在冷机或热机的一端，另保留热状态供判断。
# 两个模型复用同一输入和线程配置，结果汇总后写入本地报告。
for model in ("tiny", "base", "base", "tiny"):
    # 设备温度快照在计时前采集。wallSeconds 包含 ADB 调用、探针执行和本地结果处理。
    before = adb("shell", "dumpsys thermalservice")
    started = time.monotonic()
    output = adb(
        "shell",
        f"cd {remote} && LD_LIBRARY_PATH=. ./hushtape_model_probe transcribe sample.pcm 4 {model}.bin 2>&1",
    )
    # 仅拼接带起止时间的字幕行，忽略探针诊断输出。完整输出另存到报告供复核。
    hypothesis = "".join(
        line.split("\t", 2)[2] for line in output.splitlines() if re.match(r"^\d+\t\d+\t", line)
    )
    # 以归一化后的参考字符数为分母。替换、漏字和多认的字符都由编辑距离计入。
    cer = edit_distance(characters(reference), characters(hypothesis)) / max(
        1, len(characters(reference))
    )
    results.append(
        dict(
            model=model,
            characterErrorRate=cer,
            hypothesis=hypothesis,
            wallSeconds=time.monotonic() - started,
            output=output,
            thermalBefore=before,
            thermalAfter=adb("shell", "dumpsys thermalservice"),
        )
    )
report = LAB / "tiny-base-comparison.json"
report.write_text(
    json.dumps(
        dict(
            sampleSha256=hashlib.sha256((LAB / "sample.pcm").read_bytes()).hexdigest(),
            reference=(LAB / "sample.tsv").read_text(encoding="utf-8"),
            runs=results,
        ),
        ensure_ascii=False,
        indent=2,
    ),
    encoding="utf-8",
)
print(report)
