# 准备离线测试所需的音频样本。调用 FFmpeg 把上游样本转成 native 探针需要的 16 kHz 单声道 PCM。

import pathlib
import tarfile
import urllib.request
import subprocess

root = pathlib.Path(__file__).resolve().parents[1] / ".gradle" / "model-lab"
root.mkdir(parents=True, exist_ok=True)
source = (
    "https://huggingface.co/datasets/google/fleurs/resolve/"
    "3c5cd38623376cb92bc769d5193891b564853276/data/cmn_hans_cn/"
)
if not (root / "dev.tsv").exists():
    with urllib.request.urlopen(source + "dev.tsv", timeout=40) as stream:
        (root / "dev.tsv").write_bytes(stream.read())
# 以语料文件名关联标注，便于从流式压缩包中筛选音频。
labels = {}
for line in (root / "dev.tsv").read_text(encoding="utf-8").splitlines():
    fields = line.split("\t")
    labels[fields[1]] = (fields[2], int(fields[5]), fields[6].upper())

url = source + "audio/dev.tar.gz?download=true"
selected = {}
# 以流式模式读取公开数据集 tar，只取两条固定样本。避免为合成小测试文件在本地保存整个压缩包。
# 顺序读取归档，收集到所需说话人样本后结束扫描。
with urllib.request.urlopen(url, timeout=40) as stream, tarfile.open(
    fileobj=stream, mode="r|gz"
) as archive:
    for entry in archive:
        name = pathlib.PurePosixPath(entry.name).name
        info = labels.get(name)
        if not info or name not in {"10149760684641961155.wav", "10291819997967779677.wav"}:
            continue
        selected[info[2]] = (name, info, archive.extractfile(entry).read())
        if "MALE" in selected and "FEMALE" in selected:
            break

timeline = []
frames = bytearray()
# 交替拼接两名说话者并在中间加入静音，产生包含说话人切换和静音的可复现输入。
# 按固定顺序拼接样本，参考时间轴与输出 PCM 使用相同的样本边界。
for gender in ("FEMALE", "MALE", "FEMALE", "MALE"):
    name, info, data = selected[gender]
    pcm = subprocess.run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-i",
            "pipe:0",
            "-ar",
            "16000",
            "-ac",
            "1",
            "-f",
            "s16le",
            "pipe:1",
        ],
        input=data,
        capture_output=True,
        check=True,
    ).stdout
    # 单声道每秒 16000 点，每点两字节，因此 32000 字节等于 1 秒。写入静音前记录当前语音的结束时间。
    start = len(frames) / 32000
    frames.extend(pcm)
    timeline.append(f"{name}\t{gender}\t{start:.3f}\t{len(frames)/32000:.3f}\t{info[0]}")
    frames.extend(b"\0" * 11200)
(root / "sample.pcm").write_bytes(frames)
(root / "sample.tsv").write_text("\n".join(timeline) + "\n", encoding="utf-8")
print(f"{len(frames)/32000:.3f} s", flush=True)
