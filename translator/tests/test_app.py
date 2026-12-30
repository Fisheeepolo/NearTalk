"""Unit tests for NearTalk FastAPI translator service."""

from __future__ import annotations

import time
from concurrent.futures import ThreadPoolExecutor

from fastapi.testclient import TestClient

from app import create_app
from config import Settings


class FakeEngine:
    def __init__(self, ready: bool = True, delay_sec: float = 0.0, fail: bool = False) -> None:
        self._ready = ready
        self._delay = delay_sec
        self._fail = fail

    @property
    def ready(self) -> bool:
        return self._ready

    def translate(self, source: str, target: str, text: str) -> str:
        if self._delay > 0:
            time.sleep(self._delay)
        if self._fail:
            raise RuntimeError("boom")
        return f"[{source}->{target}] {text}"


def _settings(**overrides) -> Settings:
    base = dict(
        model_dir="/tmp/none",
        internal_token="test-secret-token",
        intra_threads=1,
        inter_threads=1,
        beam_size=1,
        max_queue=2,
        request_timeout_sec=0.2,
        preload=False,
    )
    base.update(overrides)
    return Settings(**base)


def test_health_and_translate_success():
    app = create_app(_settings(), FakeEngine(ready=True))
    with TestClient(app) as client:
        h = client.get("/health")
        assert h.status_code == 200
        body = h.json()
        assert body["ready"] is True
        assert "zh-Hans" in body["languages"] and "it" in body["languages"]

        r = client.post(
            "/translate",
            headers={"X-Internal-Token": "test-secret-token"},
            json={"requestId": "r1", "source": "zh-Hans", "target": "en", "text": "你好"},
        )
        assert r.status_code == 200
        assert r.headers.get("cache-control") == "no-store"
        data = r.json()
        assert data["requestId"] == "r1"
        assert data["text"] == "[zh-Hans->en] 你好"
        assert data["engine"] == "m2m100-418m-int8"


def test_auth_and_validation_errors():
    app = create_app(_settings(), FakeEngine(ready=True))
    with TestClient(app) as client:
        r = client.post(
            "/translate",
            json={"requestId": "r2", "source": "zh-Hans", "target": "en", "text": "hi"},
        )
        assert r.status_code == 401
        assert r.json()["code"] == "UNAUTHORIZED"

        headers = {"X-Internal-Token": "test-secret-token"}
        assert client.post(
            "/translate",
            headers=headers,
            json={"requestId": "r3", "source": "zh-Hans", "target": "zh-Hant", "text": "你好"},
        ).json()["code"] == "SAME_LANGUAGE"

        assert client.post(
            "/translate",
            headers=headers,
            json={"requestId": "r4", "source": "xx", "target": "en", "text": "hi"},
        ).json()["code"] == "UNSUPPORTED_LANGUAGE"

        assert client.post(
            "/translate",
            headers=headers,
            json={"requestId": "r5", "source": "zh-Hans", "target": "en", "text": " \u3000\u00a0 "},
        ).status_code == 400

        big = client.post(
            "/translate",
            headers=headers,
            json={"requestId": "r6", "source": "zh-Hans", "target": "en", "text": "中" * 201},
        )
        assert big.status_code == 413
        assert big.json()["code"] == "PAYLOAD_TOO_LARGE"


def test_timeout_and_unavailable():
    app_timeout = create_app(_settings(request_timeout_sec=0.05), FakeEngine(ready=True, delay_sec=0.25))
    with TestClient(app_timeout) as client:
        r = client.post(
            "/translate",
            headers={"X-Internal-Token": "test-secret-token"},
            json={"requestId": "t1", "source": "zh-Hans", "target": "en", "text": "慢请求"},
        )
        assert r.status_code == 504
        assert r.json()["code"] == "TRANSLATION_TIMEOUT"
        assert r.json()["retryable"] is True

    app_unready = create_app(_settings(), FakeEngine(ready=False))
    with TestClient(app_unready) as client:
        r = client.post(
            "/translate",
            headers={"X-Internal-Token": "test-secret-token"},
            json={"requestId": "t2", "source": "zh-Hans", "target": "en", "text": "hello"},
        )
        assert r.status_code == 503
        assert r.json()["code"] == "MODEL_UNAVAILABLE"


def test_queue_full():
    app = create_app(_settings(max_queue=1, request_timeout_sec=1.0), FakeEngine(ready=True, delay_sec=0.25))
    with TestClient(app) as client:
        headers = {"X-Internal-Token": "test-secret-token"}

        def call(req_id: str):
            return client.post(
                "/translate",
                headers=headers,
                json={"requestId": req_id, "source": "en", "target": "ja", "text": "Hello"},
            )

        with ThreadPoolExecutor(max_workers=2) as pool:
            f1 = pool.submit(call, "q1")
            time.sleep(0.05)
            f2 = pool.submit(call, "q2")
            r1, r2 = f1.result(), f2.result()
        codes = sorted([r1.status_code, r2.status_code])
        assert codes == [200, 503]
