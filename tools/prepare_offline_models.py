# 制作 ARM64 离线制品的入口。获取并校验权重与上游运行库，构建 JNI，并将模型、许可证和原生库组织成 Gradle 的资源目录。

"""Prepare the ARM64 offline assets and native libraries with Python 3.12 or newer."""

import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import tarfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
LAB = ROOT / ".gradle" / "model-lab"
BUNDLE = ROOT / ".gradle" / "offline-bundle"
WHISPER = "9386f239401074690479731c1e41683fbbeac557"
SHERPA = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
SHERPA_SOURCE = "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v1.13.2"


# 本地缓存按预期摘要判断是否复用，下载后的文件通过校验才进入准备流程。
def download(name, url, expected=None):
    path = LAB / name
    # 本地缓存满足哈希条件时复用。网络传输写到 part，校验通过后才替换能供后续编译和打包使用的缓存。
    if path.is_file() and (expected is None or digest(path) == expected):
        return path
    pending = path.with_suffix(path.suffix + ".part")
    try:
        with urllib.request.urlopen(url, timeout=60) as source, pending.open("wb") as destination:
            shutil.copyfileobj(source, destination)
        if expected is not None and digest(pending) != expected:
            raise ValueError(f"Unexpected SHA-256 for {name}")
        pending.replace(path)
        return path
    finally:
        pending.unlink(missing_ok=True)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def extract(archive, output):
    output.mkdir(parents=True, exist_ok=True)
    with tarfile.open(archive) as contents:
        # 压缩包仅作为数据释放。tarfile 的 data 过滤器限制危险的路径和链接类型。
        contents.extractall(output, filter="data")


# 模型权重、原生依赖和构建产物最终按 app 模块的资源目录组织。
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--cmake", default="cmake")
    parser.add_argument("--ninja")
    parser.add_argument(
        "--sample",
        type=Path,
        help="Optional signed 16-bit little-endian 16 kHz mono PCM, for tests only",
    )
    args = parser.parse_args()
    LAB.mkdir(parents=True, exist_ok=True)
    base = download(
        "base.bin",
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin?download=true",
        "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
    )
    vad = download(
        "silero_vad.onnx",
        f"{SHERPA}/asr-models/silero_vad.onnx",
        "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
    )
    embedding = download(
        "embedding.onnx",
        f"{SHERPA}/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx",
        "e9848563da86f263117134dfd7ad63c92355b37de492b55e325400c9d9c39012",
    )
    segmentation = download(
        "segmentation.tar.bz2",
        f"{SHERPA}/speaker-segmentation-models/sherpa-onnx-pyannote-segmentation-3-0.tar.bz2",
        "24615ee884c897d9d2ba09bb4d30da6bb1b15e685065962db5b02e76e4996488",
    )
    platform = download(
        "sherpa-platform.tar.bz2",
        f"{SHERPA}/v1.13.2/sherpa-onnx-v1.13.2-android.tar.bz2",
        "fc4d17941152941a883b0cfabfc9acac118682324e9f97df6c1ae1360bc7bc8e",
    )
    source = download(
        "whisper.tar.gz",
        f"https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/{WHISPER}",
        "0cc49e22729edd3cd2e7727522b456f459e1860fe65e975b39ce1a194857f9d5",
    )
    whisper = LAB / f"whisper.cpp-{WHISPER}"
    sherpa = LAB / "sherpa"
    segmentation_dir = LAB / "sherpa-onnx-pyannote-segmentation-3-0"
    # 各依赖独立检查解包标志，已准备好的源码和预编译库可在重复构建时复用。
    if not (whisper / "CMakeLists.txt").exists():
        extract(source, LAB)
    if not (segmentation_dir / "model.onnx").exists():
        extract(segmentation, LAB)
    if not (sherpa / "jniLibs/arm64-v8a/libonnxruntime.so").exists():
        extract(platform, sherpa)
    if not (sherpa / "c-api.h").exists():
        shutil.copyfile(
            download(
                "c-api.h",
                f"{SHERPA_SOURCE}/sherpa-onnx/c-api/c-api.h",
                "437b1279047877167d8fadc74a60d47f3df514d703fdac1c1b6851da9bc2fdb4",
            ),
            sherpa / "c-api.h",
        )

    # 先用 Android NDK 交叉编译 ARM64 动态库，探针也由同一份 C++ 实现编译，便于在手机独立确认权重。
    native = LAB / "app-native"
    ndk = args.ndk.resolve()
    libs = sherpa / "jniLibs/arm64-v8a"
    command = [
        args.cmake,
        "-S",
        str(ROOT / "app/src/main/cpp"),
        "-B",
        str(native),
        "-G",
        "Ninja",
        f'-DCMAKE_TOOLCHAIN_FILE={(ndk / "build/cmake/android.toolchain.cmake").as_posix()}',
        "-DANDROID_ABI=arm64-v8a",
        "-DANDROID_PLATFORM=android-24",
        "-DANDROID_STL=c++_static",
        f"-DWHISPER_SOURCE={whisper.as_posix()}",
        f"-DSHERPA_INCLUDE_DIR={sherpa.as_posix()}",
        f"-DSHERPA_LIBRARY_DIR={libs.as_posix()}",
        "-DHUSHTAPE_BUILD_MODEL_PROBE=ON",
        "-DCMAKE_BUILD_TYPE=Release",
    ]
    if args.ninja:
        command.append(f"-DCMAKE_MAKE_PROGRAM={args.ninja}")
    subprocess.run(command, check=True)
    subprocess.run([args.cmake, "--build", str(native), "--parallel"], check=True)

    # Gradle 消费这一套目录。把通用的随包权重放入 assets，原生库按 ABI 放入 jniLibs，测试样本另放 test-assets。
    assets = BUNDLE / "assets/offline-models"
    jni = BUNDLE / "jniLibs/arm64-v8a"
    assets.mkdir(parents=True, exist_ok=True)
    jni.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(base, assets / "base.bin")
    shutil.copyfile(vad, assets / vad.name)
    shutil.copyfile(embedding, assets / embedding.name)
    shutil.copyfile(segmentation_dir / "model.onnx", assets / "segmentation.onnx")
    shutil.copyfile(native / "libhushtape_offline.so", jni / "libhushtape_offline.so")
    # 从目标 NDK 查找 llvm-strip，仅处理待打包的库副本，保留构建目录中的原始产物。
    strip = next(
        path
        for path in (ndk / "toolchains/llvm/prebuilt").glob("*/bin/llvm-strip*")
        if path.name in {"llvm-strip", "llvm-strip.exe"}
    )
    subprocess.run(
        [str(strip), "--strip-unneeded", str(jni / "libhushtape_offline.so")], check=True
    )
    # JNI 库依赖的动态库需要一同分发，目录结构与 Gradle 的 jniLibs 配置一致。
    for name in ("libonnxruntime.so", "libsherpa-onnx-c-api.so"):
        shutil.copyfile(libs / name, jni / name)
    # 许可证和归因与对应的模型、引擎一起收进 assets，离线安装包可自带这些上游信息。
    notices = [
        (
            "Silero VAD (MIT)",
            download(
                "silero-license.txt",
                "https://raw.githubusercontent.com/snakers4/silero-vad/master/LICENSE",
            ),
        ),
        ("Whisper.cpp (MIT)", whisper / "LICENSE"),
        (
            "Whisper weights, OpenAI (MIT)",
            download(
                "whisper-license.txt",
                "https://raw.githubusercontent.com/openai/whisper/main/LICENSE",
            ),
        ),
        ("Sherpa-ONNX (Apache-2.0)", download("sherpa-license.txt", f"{SHERPA_SOURCE}/LICENSE")),
        (
            "ONNX Runtime 1.24.3 (MIT)",
            download(
                "ort-license.txt",
                "https://cdn.jsdelivr.net/gh/microsoft/onnxruntime@v1.24.3/LICENSE",
            ),
        ),
        (
            "ONNX Runtime 1.24.3 third-party notices",
            download(
                "ort-notices.txt",
                "https://cdn.jsdelivr.net/gh/microsoft/onnxruntime@v1.24.3/ThirdPartyNotices.txt",
            ),
        ),
        (
            "pyannote/segmentation-3.0, CNRS (MIT), Sherpa-ONNX ONNX export",
            segmentation_dir / "LICENSE",
        ),
        (
            "WeSpeaker VoxCeleb ResNet34-LM (CC BY 4.0), WenET/WeSpeaker",
            download(
                "cc-by-4.0.txt",
                "https://raw.githubusercontent.com/spdx/license-list-data/main/text/CC-BY-4.0.txt",
            ),
        ),
    ]
    attribution = (
        "WeSpeaker ONNX export with Sherpa-ONNX metadata: "
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx\n"
        "License declaration: https://github.com/wenet-e2e/wespeaker/blob/master/docs/pretrained.md\n"
        "Whisper GGML conversion: https://huggingface.co/ggerganov/whisper.cpp\n"
        "Segmentation source: https://huggingface.co/pyannote/segmentation-3.0\n"
    )
    (assets / "LICENSES.txt").write_text(
        attribution
        + "\n\n".join(
            f'{label}\n{path.read_text(encoding="utf-8-sig")}' for label, path in notices
        ),
        encoding="utf-8",
    )
    # 测试音频只用于设备探测，与正式模型资源分开生成。
    if args.sample:
        fixture = BUNDLE / "test-assets"
        fixture.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(args.sample, fixture / "sample.pcm")
    print(f"Prepared offline APK input in {BUNDLE}")


if __name__ == "__main__":
    main()
