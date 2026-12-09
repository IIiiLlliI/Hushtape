import pathlib
import tarfile
import urllib.request
import subprocess

root = pathlib.Path(__file__).resolve().parents[1] / '.gradle' / 'model-lab'
root.mkdir(parents=True, exist_ok=True)
source = ('https://huggingface.co/datasets/google/fleurs/resolve/'
          '3c5cd38623376cb92bc769d5193891b564853276/data/cmn_hans_cn/')
if not (root / 'dev.tsv').exists():
    with urllib.request.urlopen(source + 'dev.tsv', timeout=40) as stream:
        (root / 'dev.tsv').write_bytes(stream.read())
labels = {}
for line in (root / 'dev.tsv').read_text(encoding='utf-8').splitlines():
    fields = line.split('\t')
    labels[fields[1]] = (fields[2], int(fields[5]), fields[6].upper())

url = source + 'audio/dev.tar.gz?download=true'
selected = {}
with urllib.request.urlopen(url, timeout=40) as stream, tarfile.open(fileobj=stream, mode='r|gz') as archive:
    for entry in archive:
        name = pathlib.PurePosixPath(entry.name).name
        info = labels.get(name)
        if not info or name not in {'10149760684641961155.wav', '10291819997967779677.wav'}:
            continue
        selected[info[2]] = (name, info, archive.extractfile(entry).read())
        if 'MALE' in selected and 'FEMALE' in selected:
            break

timeline = []
frames = bytearray()
for gender in ('FEMALE', 'MALE', 'FEMALE', 'MALE'):
    name, info, data = selected[gender]
    pcm = subprocess.run(['ffmpeg', '-v', 'error', '-i', 'pipe:0', '-ar', '16000', '-ac', '1',
                          '-f', 's16le', 'pipe:1'], input=data, capture_output=True, check=True).stdout
    start = len(frames) / 32000
    frames.extend(pcm)
    timeline.append(f'{name}\t{gender}\t{start:.3f}\t{len(frames)/32000:.3f}\t{info[0]}')
    frames.extend(b'\0' * 11200)
(root / 'sample.pcm').write_bytes(frames)
(root / 'sample.tsv').write_text('\n'.join(timeline) + '\n', encoding='utf-8')
print(f'{len(frames)/32000:.3f} s', flush=True)
