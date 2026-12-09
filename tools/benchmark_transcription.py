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
    return subprocess.run([args.adb, "-s", args.serial, *commands], check=True, capture_output=True, text=True, encoding="utf-8").stdout
services = adb("shell", "dumpsys activity services com.example.hushtape")
if "ServiceRecord" in services:
    raise SystemExit("Hushtape service is active; finish recording/transcription before benchmarking.")
remote = "/data/local/tmp/hushtape-benchmark"
adb("shell", "mkdir -p " + remote)
files = [LAB / "app-native/hushtape_model_probe", LAB / "sample.pcm", LAB / "tiny.bin", LAB / "base.bin"]
files += list((ROOT / ".gradle/offline-bundle/jniLibs/arm64-v8a").glob("*.so"))
for file in files:
    adb("push", str(file), remote + "/" + file.name)
adb("shell", "chmod 700 " + remote + "/hushtape_model_probe")
def characters(text):
    return "".join(re.findall(r"[\u4e00-\u9fffA-Za-z0-9]", text)).lower()
def edit_distance(a, b):
    row = list(range(len(b) + 1))
    for i, left in enumerate(a, 1):
        next_row = [i]
        for j, right in enumerate(b, 1):
            next_row.append(min(next_row[-1]+1, row[j]+1, row[j-1]+(left != right)))
        row = next_row
    return row[-1]
reference = "".join(line.split("\t", 4)[4] for line in (LAB / "sample.tsv").read_text(encoding="utf-8").splitlines() if line.strip())
results = []
for model in ("tiny", "base", "base", "tiny"):
    before = adb("shell", "dumpsys thermalservice")
    started = time.monotonic()
    output = adb("shell", f"cd {remote} && LD_LIBRARY_PATH=. ./hushtape_model_probe transcribe sample.pcm 4 {model}.bin 2>&1")
    hypothesis = "".join(line.split("\t", 2)[2] for line in output.splitlines() if re.match(r"^\d+\t\d+\t", line))
    cer = edit_distance(characters(reference), characters(hypothesis)) / max(1, len(characters(reference)))
    results.append(dict(model=model, characterErrorRate=cer, hypothesis=hypothesis, wallSeconds=time.monotonic()-started, output=output, thermalBefore=before,
                        thermalAfter=adb("shell", "dumpsys thermalservice")))
report = LAB / "tiny-base-comparison.json"
report.write_text(json.dumps(dict(sampleSha256=hashlib.sha256((LAB / "sample.pcm").read_bytes()).hexdigest(),
    reference=(LAB / "sample.tsv").read_text(encoding="utf-8"), runs=results), ensure_ascii=False, indent=2), encoding="utf-8")
print(report)
