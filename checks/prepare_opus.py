"""Prepare the external Android asset root for -PntOpusAssets (Python 3.10+)."""
import argparse
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import stat
import struct
import sys
import tempfile
from typing import NamedTuple
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "android/app/src/main/assets/opus"
MODELS = {
    "encoder": "encoder_model_quantized.onnx",
    "decoder": "decoder_model_merged_quantized.onnx",
}


class Entry(NamedTuple):
    name: str
    size: int
    sha256: str
    url: str


def manifest():
    # Keep the order and four single-space-separated fields used by OpusModelFiles.
    with (ASSETS / "manifest.txt").open(encoding="utf-8") as f:
        lines = [line.rstrip("\n") for line in f]
    if len(lines) != 6:
        raise ValueError("manifest.txt: expected exactly six entries")
    entries = []
    for lang, target in (("en", "zh"), ("zh", "en")):
        base = f"https://huggingface.co/Xenova/opus-mt-{lang}-{target}/resolve/"
        revision = None
        for kind in ("dict", *MODELS):
            name = f"{lang}.dict" if kind == "dict" else f"{lang}-{kind}.onnx"
            fields = lines[len(entries)].split(" ")
            if (len(fields) != 4 or fields[0] != name
                    or not re.fullmatch("[0-9]{1,9}", fields[1]) or int(fields[1]) == 0
                    or not re.fullmatch("[0-9a-f]{64}", fields[2])):
                raise ValueError(f"manifest.txt: invalid entry for {name}")
            url = fields[3]
            if kind == "dict":
                if url != "-":
                    raise ValueError(f"manifest.txt: expected bundled dictionary {name}")
            else:
                rev = url.removeprefix(base).split("/", 1)[0]
                if (not re.fullmatch("[0-9a-f]{40}", rev) or revision not in (None, rev)
                        or url != f"{base}{rev}/onnx/{MODELS[kind]}"):
                    raise ValueError(f"manifest.txt: invalid or inconsistent pinned URL for {name}")
                revision = rev
            entries.append(Entry(name, int(fields[1]), fields[2], url))
    return entries


class HuggingFaceRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        url = urlsplit(newurl)
        host = url.hostname or ""
        if (url.scheme != "https" or url.username is not None or url.port not in (None, 443)
                or not (host == "huggingface.co" or host.endswith((".huggingface.co", ".hf.co")))):
            raise ValueError("refused redirect outside Hugging Face HTTPS")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def source(entry, cache):
    if cache is not None:
        path = cache / ("opus" + entry.name[:2]) / "onnx" / entry.url.rsplit("/", 1)[1]
        if not path.is_file():
            raise ValueError(f"missing cache file: {path}")
        return path.open("rb")
    request = Request(entry.url, headers={"Accept-Encoding": "identity"})
    response = build_opener(HuggingFaceRedirect()).open(request, timeout=60)
    if response.status != 200:
        response.close()
        raise ValueError(f"{entry.name}: unexpected HTTP {response.status}")
    return response


def verify(entry, stream, output=None):
    digest = hashlib.sha256()
    size = 0
    while chunk := stream.read(1024 * 1024):
        size += len(chunk)
        if size > entry.size:
            raise ValueError(f"{entry.name}: exceeds {entry.size} bytes")
        digest.update(chunk)
        if output is not None:
            output.write(chunk)
    if size != entry.size:
        raise ValueError(f"{entry.name}: expected {entry.size} bytes, got {size}")
    if digest.hexdigest() != entry.sha256:
        raise ValueError(f"{entry.name}: SHA-256 mismatch")


def install(entry, dest, cache):
    print("Copying" if cache is not None else "Downloading", entry.name, flush=True)
    with source(entry, cache) as stream:
        temp = tempfile.NamedTemporaryFile(dir=dest.parent, suffix=".part", delete=False)
        part = Path(temp.name)
        try:
            with temp:
                verify(entry, stream, temp)
            # Publish complete files only. Neither operation replaces an existing file.
            if os.name == "nt":
                part.rename(dest)
            else:
                os.link(part, dest)
        finally:
            part.unlink(missing_ok=True)


def check_dict(lang, cache):
    """Reconstruct only these two fixed SentencePiece exports, entirely in memory."""
    folder = cache / ("opus" + lang)
    vocab = json.loads((folder / "vocab.json").read_bytes())
    if (not isinstance(vocab, dict) or len(vocab) != 65001 or vocab.get("<unk>") != 1
            or not all(type(i) is int for i in vocab.values())
            or sorted(vocab.values()) != list(range(65001))):
        raise ValueError(f"{lang}: invalid vocabulary")
    data = bytearray(struct.pack(">I", len(vocab)))

    def write_string(s):
        raw = s.encode("utf-8")
        data.extend(struct.pack(">H", len(raw)))
        data.extend(raw)

    for token in sorted(vocab, key=vocab.get):
        write_string(token)
    data.extend(struct.pack(">I", 31997))
    # Both pinned ModelProtos start with 32,000 pieces, with one-byte lengths.
    # Fields: UTF-8 token, float32 score (little endian), optional type.
    with (folder / "source.spm").open("rb") as f:
        for _ in range(32000):
            tag, size = struct.unpack("BB", f.read(2))
            piece = f.read(size)
            if tag != 10 or not 8 <= size < 128 or len(piece) != size or piece[0] != 10:
                raise ValueError(f"{lang}: unexpected SentencePiece layout")
            end = 2 + piece[1]
            if piece[end:end + 1] != b"\x15" or len(piece) < end + 5:
                raise ValueError(f"{lang}: invalid SentencePiece score")
            kind = piece[end + 5:]
            if kind in (b"\x18\x02", b"\x18\x03", b"\x18\x05"):  # unknown, control, unused
                continue
            if kind:
                raise ValueError(f"{lang}: unexpected SentencePiece type")
            token = piece[2:end].decode("utf-8")
            write_string(token)
            data.extend(struct.pack(">I", vocab.get(token, 1)))
            data.extend(piece[end + 1:end + 5][::-1])
    if data != (ASSETS / f"{lang}.dict").read_bytes():
        raise ValueError(f"{lang}.dict: reconstruction differs from the repository")
    print("Reproduced", f"{lang}.dict")


def is_link(path):
    # Path.is_symlink() alone does not catch Windows directory junctions.
    try:
        info = path.lstat()
    except FileNotFoundError:
        return False
    if os.name == "nt":
        return bool(info.st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT)
    return stat.S_ISLNK(info.st_mode)


def prepare(args):
    entries = manifest()
    for entry in entries:
        if entry.url == "-":
            with (ASSETS / entry.name).open("rb") as f:
                verify(entry, f)
            print("Verified", entry.name)
            if args.check_dicts:
                check_dict(entry.name[:2], args.cache)

    out = args.out.resolve()
    if ROOT == out or ROOT in out.parents or out in ROOT.parents or is_link(args.out):
        raise ValueError("choose a dedicated external directory outside the source tree")
    if args.cache is not None:
        cache = args.cache.resolve()
        if cache == out or cache in out.parents or out in cache.parents:
            raise ValueError("output and read-only cache must be separate directories")

    # Gradle includes everything under out. Reject stray files before writing anything.
    folder = out / "opus"
    models = {e.name: e for e in entries if e.url != "-"}
    if out.exists():
        for item in out.iterdir():
            if item.name != "opus" or is_link(item) or not item.is_dir():
                raise ValueError(f"unexpected item in asset root: {item}")
    if folder.exists():
        for item in folder.iterdir():
            if item.name not in models or is_link(item) or not item.is_file():
                raise ValueError(f"unexpected asset: {item}")
            with item.open("rb") as f:
                verify(models.pop(item.name), f)
            print("Verified", item.name)
    if models and args.verify_only:
        raise ValueError("missing assets: " + ", ".join(models))
    if models:
        folder.mkdir(parents=True, exist_ok=True)
        for entry in models.values():
            install(entry, folder / entry.name, args.cache)
    print(f'Ready: "-PntOpusAssets={out}"')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True, help="dedicated asset root outside NearTalk")
    parser.add_argument("--cache", type=Path, help="read only from opusen/ and opuszh/ here, never use the network")
    parser.add_argument("--verify-only", action="store_true", help="check existing output without writing or downloading")
    parser.add_argument("--check-dicts", action="store_true", help="also reproduce dictionaries from --cache in memory")
    args = parser.parse_args()
    if args.check_dicts and args.cache is None:
        parser.error("--check-dicts requires --cache")
    try:
        prepare(args)
    except (OSError, ValueError, struct.error, http.client.HTTPException) as exc:
        sys.exit(f"error: {exc}")


if __name__ == "__main__":
    main()
