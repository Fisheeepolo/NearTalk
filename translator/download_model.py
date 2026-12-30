"""Download and verify pinned M2M100 418M CT2 INT8 weights."""

from __future__ import annotations

import argparse
import os
from pathlib import Path

from huggingface_hub import hf_hub_download

from config import MODEL_FILES, MODEL_REPO, MODEL_REVISION


def download(out_dir: str) -> None:
    target = Path(out_dir)
    target.mkdir(parents=True, exist_ok=True)
    for filename in MODEL_FILES:
        dest = target / filename
        if dest.is_file() and dest.stat().st_size > 0:
            print(f"Exists: {filename} ({dest.stat().st_size} bytes)")
            continue
        print(f"Downloading {filename} from {MODEL_REPO}@{MODEL_REVISION[:8]}...")
        hf_hub_download(
            repo_id=MODEL_REPO,
            revision=MODEL_REVISION,
            filename=filename,
            local_dir=str(target),
        )
        print(f"Saved: {filename} ({dest.stat().st_size} bytes)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--out",
        default=os.environ.get(
            "NEARTALK_MODEL_DIR", "/opt/neartalk-translator/models/m2m100_418M-ct2-int8"
        ),
    )
    args = parser.parse_args()
    download(args.out)
