"""FastAPI translation service for NearTalk (Coreyun internal API)."""

from __future__ import annotations

import asyncio
import hmac
import logging
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import asynccontextmanager
from typing import Optional

from fastapi import FastAPI, Header, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from config import (
    ENGINE_NAME,
    LANGUAGE_MAP,
    MAX_TEXT_BYTES,
    SUPPORTED_LANGUAGES,
    Settings,
    is_blank,
)
from engine import M2M100Engine, TranslationEngine

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)
logger = logging.getLogger("neartalk.translator.api")


class TranslateRequest(BaseModel):
    requestId: str = Field(..., min_length=1, max_length=128)
    source: str = Field(..., min_length=2, max_length=16)
    target: str = Field(..., min_length=2, max_length=16)
    text: str = Field(..., min_length=1, max_length=1200)


def _error_response(
    status_code: int, code: str, message: str, retryable: bool, request_id: str = ""
) -> JSONResponse:
    return JSONResponse(
        status_code=status_code,
        content={
            "code": code,
            "message": message,
            "retryable": retryable,
            "requestId": request_id,
        },
        headers={"Cache-Control": "no-store"},
    )


def create_app(
    settings: Optional[Settings] = None,
    engine_override: Optional[TranslationEngine] = None,
) -> FastAPI:
    cfg = settings or Settings.from_env()
    executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="ct2-worker")
    state: dict[str, object] = {
        "engine": engine_override,
        "in_flight": 0,
        "lock": asyncio.Lock(),
    }

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        if state["engine"] is None:
            eng = M2M100Engine(cfg)
            if cfg.preload:
                try:
                    eng.load()
                except Exception as exc:
                    logger.error("Failed to preload model: %s", exc)
            state["engine"] = eng
        try:
            yield
        finally:
            executor.shutdown(wait=False, cancel_futures=True)

    app = FastAPI(title="NearTalk Translator", version="1.0.0", lifespan=lifespan)

    def _authorized(token_header: Optional[str]) -> bool:
        expected = cfg.internal_token
        if not expected:
            return True
        if not token_header:
            return False
        return hmac.compare_digest(token_header, expected)

    @app.get("/health")
    async def health():
        eng: Optional[TranslationEngine] = state.get("engine")  # type: ignore[assignment]
        ready = bool(eng and eng.ready)
        return JSONResponse(
            status_code=200,
            content={
                "ok": True,
                "ready": ready,
                "engine": ENGINE_NAME,
                "languages": list(SUPPORTED_LANGUAGES),
                "queueSize": state["in_flight"],
                "maxQueue": cfg.max_queue,
            },
            headers={"Cache-Control": "no-store"},
        )

    @app.post("/translate")
    async def translate(
        req: TranslateRequest,
        request: Request,
        x_internal_token: Optional[str] = Header(default=None, alias="X-Internal-Token"),
    ):
        if not _authorized(x_internal_token):
            return _error_response(401, "UNAUTHORIZED", "Invalid internal token", False, req.requestId)

        if req.source not in LANGUAGE_MAP or req.target not in LANGUAGE_MAP:
            return _error_response(
                400, "UNSUPPORTED_LANGUAGE", "Unsupported source or target language", False, req.requestId
            )

        if LANGUAGE_MAP[req.source] == LANGUAGE_MAP[req.target]:
            return _error_response(
                400, "SAME_LANGUAGE", "Source and target map to the same language", False, req.requestId
            )

        if is_blank(req.text):
            return _error_response(400, "BAD_REQUEST", "Text must not be blank", False, req.requestId)

        text_bytes = len(req.text.encode("utf-8"))
        if text_bytes > MAX_TEXT_BYTES:
            return _error_response(
                413, "PAYLOAD_TOO_LARGE", "Text exceeds 600 UTF-8 bytes", False, req.requestId
            )

        eng: Optional[TranslationEngine] = state.get("engine")  # type: ignore[assignment]
        if eng is None or not eng.ready:
            return _error_response(
                503, "MODEL_UNAVAILABLE", "Translation model is not ready", True, req.requestId
            )

        lock: asyncio.Lock = state["lock"]  # type: ignore[assignment]
        async with lock:
            if int(state["in_flight"]) >= cfg.max_queue:  # type: ignore[arg-type]
                return _error_response(
                    503, "QUEUE_FULL", "Translation queue is full", True, req.requestId
                )
            state["in_flight"] = int(state["in_flight"]) + 1  # type: ignore[arg-type]

        t0 = time.monotonic()
        try:
            loop = asyncio.get_running_loop()
            future = loop.run_in_executor(executor, eng.translate, req.source, req.target, req.text)
            translated = await asyncio.wait_for(future, timeout=cfg.request_timeout_sec)
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            # Never log plaintext or translation output.
            logger.info(
                "translate ok req=%s pair=%s->%s bytes=%d elapsedMs=%d",
                req.requestId,
                req.source,
                req.target,
                text_bytes,
                elapsed_ms,
            )
            return JSONResponse(
                status_code=200,
                content={
                    "requestId": req.requestId,
                    "text": translated,
                    "source": req.source,
                    "target": req.target,
                    "engine": ENGINE_NAME,
                    "elapsedMs": elapsed_ms,
                },
                headers={"Cache-Control": "no-store"},
            )
        except asyncio.TimeoutError:
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            logger.warning(
                "translate timeout req=%s pair=%s->%s elapsedMs=%d",
                req.requestId,
                req.source,
                req.target,
                elapsed_ms,
            )
            return _error_response(
                504, "TRANSLATION_TIMEOUT", "Translation timed out", True, req.requestId
            )
        except Exception:
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            logger.warning(
                "translate error req=%s pair=%s->%s elapsedMs=%d",
                req.requestId,
                req.source,
                req.target,
                elapsed_ms,
            )
            return _error_response(
                503, "MODEL_UNAVAILABLE", "Translation inference failed", True, req.requestId
            )
        finally:
            async with lock:
                state["in_flight"] = max(0, int(state["in_flight"]) - 1)  # type: ignore[arg-type]

    return app


app = create_app()
