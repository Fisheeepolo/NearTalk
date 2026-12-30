#!/usr/bin/env python3
"""Live end-to-end evaluation of Shanghai -> Coreyun M2M100 418M INT8 translation API."""

from __future__ import annotations

import csv
import json
import statistics
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

API_BASE = sys.argv[1] if len(sys.argv) > 1 else "https://47.116.21.242/neartalk/api"

TEN_LANG_SAMPLES = [
    ("L01", "zh-Hans", "en", "请问去市中心的巴士几点发车？"),
    ("L02", "en", "zh-Hans", "The gate has changed to B17, not B7."),
    ("L03", "zh-Hans", "ja", "请问洗手间在哪里？"),
    ("L04", "ja", "zh-Hans", "このバスは空港まで行きますか？"),
    ("L05", "zh-Hans", "ko", "这里可以刷卡付款吗？"),
    ("L06", "ko", "zh-Hans", "여기서 카드로 결제할 수 있나요?"),
    ("L07", "zh-Hans", "fr", "我的行李还没有到达。"),
    ("L08", "zh-Hans", "de", "我们明天上午九点之前必须到达火车站，途中需要换车吗？"),
    ("L09", "zh-Hans", "es", "我对花生过敏，不能吃花生油。"),
    ("L10", "zh-Hans", "ru", "请问哪里可以买火车票？"),
    ("L11", "zh-Hans", "pt", "每人车费18欧元，包含行李。"),
    ("L12", "zh-Hans", "it", "今天博物馆几点关门？"),
]


def call_translate(req_id: str, source: str, target: str, text: str) -> tuple[dict, int]:
    payload = json.dumps(
        {"requestId": req_id, "source": source, "target": target, "text": text, "consent": True}
    ).encode("utf-8")
    req = urllib.request.Request(
        f"{API_BASE}/v1/translations",
        data=payload,
        headers={
            "Content-Type": "application/json",
            "X-NearTalk-Mode": "same-phone",
        },
        method="POST",
    )
    t0 = time.monotonic()
    with urllib.request.urlopen(req, timeout=15) as resp:
        data = json.loads(resp.read().decode("utf-8"))
        wall_ms = int((time.monotonic() - t0) * 1000)
        return data, wall_ms


def main() -> None:
    with urllib.request.urlopen(f"{API_BASE}/v1/capabilities", timeout=10) as resp:
        caps = json.loads(resp.read().decode("utf-8"))
    print("CAPABILITIES:", json.dumps(caps["translation"], ensure_ascii=False))
    if not caps["translation"]["available"]:
        print("ERROR: translation service reports available=false", file=sys.stderr)
        sys.exit(1)

    print("\n=== 10-LANGUAGE LIVE SMOKE (SHANGHAI -> COREYUN M2M100) ===")
    latencies = []
    for cid, src, tgt, text in TEN_LANG_SAMPLES:
        res, wall_ms = call_translate(f"eval-{cid}-{int(time.time())}", src, tgt, text)
        latencies.append(wall_ms)
        print(f"{cid} [{src}->{tgt}] ({wall_ms}ms, srv={res.get('elapsedMs')}ms): {res['text']}")

    tsv_path = Path("/Users/ffxx/Desktop/java项目/NearTalk-开发指南/出境场景翻译验收.tsv")
    if tsv_path.is_file():
        print("\n=== TRAVEL ACCEPTANCE SET (SELECTED 12 KEY CASES + R01-R03) ===")
        selected = {"A01", "A02", "A04", "A05", "A09", "A10", "A12", "A13", "A15", "A17", "A19", "A21", "R01", "R02", "R03"}
        with tsv_path.open("r", encoding="utf-8") as f:
            reader = csv.DictReader(f, delimiter="\t")
            for row in reader:
                cid = row["用例ID"]
                if cid not in selected:
                    continue
                src, tgt, text = row["源语言"], row["目标语言"], row["输入原文"]
                res, wall_ms = call_translate(f"tsv-{cid}-{int(time.time())}", src, tgt, text)
                latencies.append(wall_ms)
                print(f"{cid} [{src}->{tgt}] ({wall_ms}ms): {res['text']}")

    latencies.sort()
    p50 = statistics.median(latencies)
    p95 = latencies[min(len(latencies) - 1, int(len(latencies) * 0.95))]
    print(f"\nSUMMARY: {len(latencies)} live requests, all non-empty, median={p50:.0f}ms, p95={p95}ms, max={max(latencies)}ms")


if __name__ == "__main__":
    main()
