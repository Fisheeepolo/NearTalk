"""Drive independent Java and Swift processes over an ordered, 20-byte simulated ATT channel."""
import base64
from collections import deque
import os
from pathlib import Path
import subprocess
import tempfile

BASE = Path(__file__).resolve().parent
ANDROID = BASE.parent / "android/app/src/main/java/app/neartalk"
IOS = BASE.parent / "ios/NearTalk"
data = ["Hi!", "你好 👋", "L’été à 北京", "مرحبا 123", "びょういん", "🌍" * 150] + ["a" * j for j in (5, 6, 19, 20, 21, 39, 40, 41, 599, 600)]

def verify(host_cmd, client_cmd, packs, opus=None):
    peers = [subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                             text=True, encoding="utf-8") for cmd in (host_cmd, client_cmd)]
    frames = deque()
    signals = [[], []]
    def submit(who, command):
        peer = peers[who]
        peer.stdin.write(command + "\n")
        peer.stdin.flush()
        while True:
            raw = peer.stdout.readline()
            assert raw, "peer aborted"
            value = raw.strip()
            if value == "done":
                break
            if value.startswith("part "):
                b64 = value.split(" ")[1]
                assert 1 <= len(base64.b64decode(b64)) <= 20
                frames.append((1-who, "in "+b64))
            else:
                signals[who].append(value)
    def flush():
        while frames:
            submit(*frames.popleft())

    try:
        for who in packs:
            submit(who, "packs")
        if opus is not None:
            submit(opus,"quality")
            submit(1-opus,"qualityPair")
        submit(0, "host")
        cmd, invitation = signals[0].pop().split()
        assert cmd == "invite" and invitation.startswith("NT3:") and len(invitation) == 84
        submit(1, "join "+invitation)
        flush()
        assert signals[0].pop() == ("ready en" if opus is not None else "ready fr")
        assert signals[1].pop() == "ready zh-Hans"
        node = opus if opus is not None else (min(packs) if packs else None)
        for who in range(2):
            submit(who, "role")
            assert signals[who].pop() == "role " + ("NONE" if node is None else "LOCAL" if who == node else "PEER")
        for sequence, text in enumerate(data, 1):
            encoded = base64.b64encode(text.encode("utf-8")).decode()
            submit(0, "send " + encoded)
            submit(1, "send " + encoded)
            flush()
            for events in signals:
                assert events == ["text " + encoded, "ack " + str(sequence)], events
                events.clear()
        if packs:
            # Attach in reverse order after receipts. Empty results signal failure, never a second message.
            for i in reversed(range(1,len(data)+1)):
                patch = "-" if i == 1 else base64.b64encode(("译" * (600 if i == 2 else i)).encode()).decode()
                kind="opus" if opus is not None and i>1 and i%2==0 else "patch"
                submit(node, f"{kind} {i} " + patch)
                flush()
                assert signals[1-node].pop() == f"{kind} {i} " + patch
            if len(packs) == 2:
                submit(node,"backup 4")
                flush()
                assert signals[1-node].pop() == "backup 4"
                submit(1-node,"patch 4 YWJj")
                flush()
                assert signals[node].pop() == "patch 4 YWJj"
        submit(1, "end")
        flush()
        assert signals == [["left"], []]
    finally:
        for peer in peers:
            peer.stdin.close()
            peer.wait(timeout=15)
            assert peer.returncode == 0

with tempfile.TemporaryDirectory() as folder:
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", folder, ANDROID / "Conversation.java",
                    ANDROID / "Wire.java", BASE / "Peer.java"], check=True)
    java = ["java", "-cp", folder, "app.neartalk.Peer"]
    if os.environ.get("NT_SWIFT_CHECK"):
        swift = [os.environ["NT_SWIFT_CHECK"]]
    elif os.environ.get("NT_WSL_CHECK"):
        swift = ["wsl.exe", "-d", "Ubuntu", "--exec", os.environ["NT_WSL_CHECK"]]
    else:
        binary = Path(folder) / "swift-peer"
        subprocess.run(["swiftc", IOS / "Wire.swift", BASE / "main.swift", "-o", binary], check=True)
        swift = [binary]
    for host, client, name in [(java, swift, "Java host / Swift scanner"), (swift, java, "Swift host / Java scanner")]:
        for packs in [(),(0,),(1,),(0,1)]:
            verify(host, client, packs)
            print(f"PASS {name} with packs on {packs}: roles, {2*len(data)} texts and receipts, patches, exit")
        quality_node=0 if host is java else 1
        for packs in [(quality_node,), (0,1)]:
            verify(host,client,packs,quality_node)
            print(f"PASS {name}: OPUS-MT on Android, ML Kit backup {len(packs)==2}, source labels")
