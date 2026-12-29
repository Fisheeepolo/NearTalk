"""Prepare an external Android asset root for -PntVoiceAssets (Python 3.10+)."""
import argparse
import http.client
import os
from pathlib import Path
import re
import tempfile
from urllib.request import HTTPRedirectHandler, Request, build_opener

if __package__:
    from .prepare_opus import Entry, HuggingFaceRedirect, ROOT, is_link, verify
else:
    from prepare_opus import Entry, HuggingFaceRedirect, ROOT, is_link, verify


ASSETS = ROOT / "android/app/src/main/assets/voice"
SENSE = ("https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/"
         "resolve/2365baeacb507f821a0c8120fcee3d484dba7a07/")
SILERO = "https://raw.githubusercontent.com/snakers4/silero-vad/v6.3/src/silero_vad/data/silero_vad.onnx"
URLS = {"model.int8.onnx": SENSE + "model.int8.onnx", "tokens.txt": SENSE + "tokens.txt",
        "silero_vad.onnx": SILERO}


def manifest():
    lines = (ASSETS / "manifest.txt").read_text(encoding="utf-8").splitlines()
    if len(lines) != len(URLS):
        raise ValueError("voice/manifest.txt: expected exactly three entries")
    entries = {}
    for name, line in zip(URLS, lines):
        fields = line.split(" ")
        if (len(fields) != 4 or fields[0] != name or fields[3] != URLS[name]
                or not re.fullmatch("[1-9][0-9]{0,8}", fields[1])
                or not re.fullmatch("[0-9a-f]{64}", fields[2])):
            raise ValueError(f"voice/manifest.txt: invalid entry for {name}")
        entries[name] = Entry(name, int(fields[1]), fields[2], fields[3])
    return entries


class DirectOnly(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("refused redirect for pinned Silero file")


def source(entry, cache):
    vad = entry.name == "silero_vad.onnx"
    if cache is not None:
        folder = cache if vad else cache / "sense"
        return (folder / entry.name).open("rb")
    # Hugging Face hands the model off to its HTTPS CDN. The VAD is a direct file.
    handler = DirectOnly() if vad else HuggingFaceRedirect()
    request = Request(entry.url, headers={"Accept-Encoding": "identity"})
    response = build_opener(handler).open(request, timeout=90)
    if response.status != 200:
        response.close()
        raise ValueError(f"{entry.name}: unexpected HTTP {response.status}")
    return response


def inspect_root(out, entries):
    # Everything below this directory is packaged into the APK.
    folder = out / "voice"
    if is_link(out) or is_link(folder):
        raise ValueError("asset directories cannot be links")
    if out.exists():
        for path in out.iterdir():
            if path.name != "voice" or not path.is_dir():
                raise ValueError(f"unexpected item in asset root: {path}")
    missing = entries.copy()
    if folder.exists():
        for path in folder.iterdir():
            if path.name not in entries or is_link(path) or not path.is_file():
                raise ValueError(f"unexpected asset: {path}")
            with path.open("rb") as stream:
                verify(missing.pop(path.name), stream)
            print("Verified", path.name)
    return missing


def overlaps(a, b):
    return a == b or a in b.parents or b in a.parents


def prepare(args):
    entries = manifest()
    out = args.out.resolve()
    if overlaps(ROOT, out) or is_link(args.out):
        raise ValueError("choose a dedicated external directory outside the source tree")
    if args.cache is not None and overlaps(args.cache.resolve(), out):
        raise ValueError("output and read-only cache must be separate directories")
    missing = inspect_root(out, entries)
    if missing and args.verify_only:
        raise ValueError("missing assets: " + ", ".join(missing))
    if missing:
        # Keep partial/corrupt data entirely outside Gradle's asset root.
        out.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix=".voice-", dir=out.parent) as temp:
            for entry in missing.values():
                print("Copying" if args.cache is not None else "Downloading", entry.name, flush=True)
                with source(entry, args.cache) as stream, (Path(temp) / entry.name).open("xb") as dest:
                    verify(entry, stream, dest)
            folder = out / "voice"
            if is_link(out) or is_link(folder):
                raise ValueError("asset directories cannot be links")
            folder.mkdir(parents=True, exist_ok=True)
            for name in missing:
                staged = Path(temp) / name
                # No overwrite, including in case two builders race.
                if os.name == "nt":
                    staged.rename(folder / name)
                else:
                    os.link(staged, folder / name)
    print(f'Ready: "-PntVoiceAssets={out}"')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", required=True, type=Path, help="dedicated directory outside NearTalk")
    parser.add_argument("--cache", type=Path,
                        help="offline only: read sense/{model.int8.onnx,tokens.txt} and silero_vad.onnx here")
    parser.add_argument("--verify-only", action="store_true", help="check existing files without writing or downloading")
    try:
        prepare(parser.parse_args())
    except (OSError, ValueError, http.client.HTTPException) as exc:
        parser.exit(1, f"error: {exc}\n")


if __name__ == "__main__":
    main()
