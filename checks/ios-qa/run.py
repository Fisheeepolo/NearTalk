"""Compile real Swift protocol and chat handlers with test doubles, without Xcode.

macOS:  python3 checks/ios-qa/run.py
Linux:  python3 checks/ios-qa/run.py --crypto-build-dir /path/to/Probe/.build/debug
        (use an existing SwiftPM executable build with Apple's swift-crypto).
"""
import argparse
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
src = here.parents[1] / "ios" / "NearTalk"
args = argparse.ArgumentParser(description=__doc__)
args.add_argument("--crypto-build-dir", type=Path)
opt = args.parse_args()
model = (src / "LinkModel.swift").read_text(encoding="utf8")

def section(start, stop):
    a = model.index(start)
    return model[a:model.index(stop, a)]

test = (here / "Regression.swift").read_text(encoding="utf8")
test = test.replace("// WIRE", (src / "Wire.swift").read_text(encoding="utf8"))
test = test.replace("// TYPES", section("func tr(", "/// CBCentralManager"))
test = test.replace("// TICK", section("    private func tick()", "    private func reset()"))
test = test.replace("// CHAT", section("    func send(", "    private func pump()"))

with tempfile.TemporaryDirectory(prefix="neartalk-swift-") as tmp:
    folder = Path(tmp)
    main = folder / "main.swift"
    main.write_text(test, encoding="utf8")
    binary = folder / "regression"
    cmd = ["swiftc", "-swift-version", "5", str(main), "-o", str(binary)]
    if opt.crypto_build_dir:
        build = opt.crypto_build_dir.resolve()
        objects = sorted(str(o) for lib in ("Crypto", "CCryptoBoringSSL", "CCryptoBoringSSLShims",
                                           "CryptoBoringWrapper")
                         for o in (build / (lib + ".build")).rglob("*.o"))
        if not objects:
            raise RuntimeError("No Swift Crypto objects in the specified SwiftPM build")
        cmd.extend(["-I", str(build / "Modules"), *objects])
    subprocess.run(cmd, check=True, cwd=folder)
    subprocess.run([str(binary)], check=True, cwd=folder)
