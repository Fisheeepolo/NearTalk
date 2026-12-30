"""CTranslate2 + SentencePiece M2M100 418M INT8 translation engine."""

from __future__ import annotations

import logging
import os
import time
from pathlib import Path
from typing import Protocol

from config import ENGINE_NAME, LANGUAGE_MAP, MAX_TRANSLATION_BYTES, Settings, is_blank

logger = logging.getLogger("neartalk.translator")


class TranslationEngine(Protocol):
    @property
    def ready(self) -> bool: ...

    def translate(self, source: str, target: str, text: str) -> str: ...


class M2M100Engine:
    """Single-process CTranslate2 M2M100 engine with warmup and zero content logging."""

    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._translator = None
        self._sp = None
        self._ready = False

    @property
    def ready(self) -> bool:
        return self._ready

    def load(self) -> None:
        import ctranslate2
        import sentencepiece as spm

        model_path = Path(self._settings.model_dir)
        sp_path = model_path / "sentencepiece.bpe.model"
        if not sp_path.is_file():
            sp_path = model_path / "sentencepiece.model"
        if not model_path.is_dir() or not (model_path / "model.bin").is_file() or not sp_path.is_file():
            raise FileNotFoundError(f"M2M100 CT2 model directory incomplete: {model_path}")

        t0 = time.monotonic()
        self._sp = spm.SentencePieceProcessor()
        self._sp.load(str(sp_path))
        self._translator = ctranslate2.Translator(
            str(model_path),
            device="cpu",
            compute_type="int8",
            intra_threads=self._settings.intra_threads,
            inter_threads=self._settings.inter_threads,
        )
        # Warmup once to avoid cold-start spike on first user request.
        _ = self._run_inference("zh", "en", "你好。")
        self._ready = True
        logger.info(
            "Loaded %s in %.2fs (intra=%d, inter=%d, beam=%d)",
            ENGINE_NAME,
            time.monotonic() - t0,
            self._settings.intra_threads,
            self._settings.inter_threads,
            self._settings.beam_size,
        )

    def _run_inference(self, src_code: str, tgt_code: str, text: str) -> str:
        assert self._translator is not None and self._sp is not None
        pieces = self._sp.encode(text, out_type=str)
        src_tokens = [f"__{src_code}__"] + pieces + ["</s>"]
        tgt_prefix = [f"__{tgt_code}__"]
        results = self._translator.translate_batch(
            [src_tokens],
            target_prefix=[tgt_prefix],
            beam_size=self._settings.beam_size,
            max_decoding_length=256,
            no_repeat_ngram_size=3,
        )
        hyp = results[0].hypotheses[0]
        if hyp and hyp[0] == f"__{tgt_code}__":
            hyp = hyp[1:]
        decoded = self._sp.decode(hyp).strip()
        # Enforce protocol max translation UTF-8 byte budget without breaking UTF-8.
        encoded = decoded.encode("utf-8")
        if len(encoded) > MAX_TRANSLATION_BYTES:
            decoded = encoded[:MAX_TRANSLATION_BYTES].decode("utf-8", errors="ignore").strip()
        return decoded

    def translate(self, source: str, target: str, text: str) -> str:
        if not self._ready or self._translator is None or self._sp is None:
            raise RuntimeError("Model not loaded")
        src_code = LANGUAGE_MAP[source]
        tgt_code = LANGUAGE_MAP[target]
        result = self._run_inference(src_code, tgt_code, text)
        if is_blank(result):
            raise RuntimeError("Empty translation output")
        return result


def build_engine(settings: Settings) -> M2M100Engine:
    engine = M2M100Engine(settings)
    if settings.preload and os.path.isdir(settings.model_dir):
        engine.load()
    return engine
