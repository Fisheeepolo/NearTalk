"""Configuration and language mapping for NearTalk M2M100 translator service."""

from __future__ import annotations

import os
from dataclasses import dataclass

ENGINE_NAME = "m2m100-418m-int8"
MODEL_REPO = "jncraton/m2m100_418M-ct2-int8"
MODEL_REVISION = "7c1b2620a4e58dacecbd8bf89cfd6da7eb9eb7b0"
MODEL_FILES = (
    "model.bin",
    "sentencepiece.bpe.model",
    "shared_vocabulary.json",
    "config.json",
)

# 10 core languages (11 frontend tags); zh-Hans and zh-Hant map to M2M100 'zh'.
LANGUAGE_MAP: dict[str, str] = {
    "zh-Hans": "zh",
    "zh-Hant": "zh",
    "en": "en",
    "ja": "ja",
    "ko": "ko",
    "fr": "fr",
    "de": "de",
    "es": "es",
    "ru": "ru",
    "pt": "pt",
    "it": "it",
}

SUPPORTED_LANGUAGES: tuple[str, ...] = tuple(LANGUAGE_MAP.keys())
MAX_TEXT_BYTES = 600
MAX_TRANSLATION_BYTES = 1800

# Same whitespace set as PROTOCOL.md / Wire.java / web/ble.js
_WHITESPACE_CODEPOINTS = frozenset(
    list(range(0x0000, 0x0021))
    + [0x0085, 0x00A0, 0x1680]
    + list(range(0x2000, 0x200C))
    + [0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF]
)


def is_blank(text: str | None) -> bool:
    if not text:
        return True
    return all(ord(ch) in _WHITESPACE_CODEPOINTS for ch in text)


@dataclass(frozen=True)
class Settings:
    model_dir: str
    internal_token: str
    intra_threads: int
    inter_threads: int
    beam_size: int
    max_queue: int
    request_timeout_sec: float
    preload: bool

    @classmethod
    def from_env(cls) -> "Settings":
        return cls(
            model_dir=os.environ.get(
                "NEARTALK_MODEL_DIR", "/opt/neartalk-translator/models/m2m100_418M-ct2-int8"
            ),
            internal_token=os.environ.get("NEARTALK_INTERNAL_TOKEN", ""),
            intra_threads=max(1, int(os.environ.get("CT2_INTRA_THREADS", "2"))),
            inter_threads=max(1, int(os.environ.get("CT2_INTER_THREADS", "1"))),
            beam_size=max(1, int(os.environ.get("CT2_BEAM_SIZE", "2"))),
            max_queue=max(1, int(os.environ.get("NEARTALK_MAX_QUEUE", "16"))),
            request_timeout_sec=float(os.environ.get("NEARTALK_REQUEST_TIMEOUT_SEC", "10.0")),
            preload=os.environ.get("NEARTALK_PRELOAD", "true").lower() not in ("0", "false", "no"),
        )
