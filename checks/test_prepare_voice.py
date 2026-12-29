"""Offline checks for prepare_voice.py. Run: python -B checks/test_prepare_voice.py."""
import argparse
from contextlib import redirect_stdout
import hashlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

if __package__:
    from . import prepare_voice as voice
else:
    import prepare_voice as voice


class VoiceAssets(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.out = self.root / "out"
        self.cache = self.root / "cache"
        (self.cache / "sense").mkdir(parents=True)
        self.args = argparse.Namespace(cache=self.cache, out=self.out, verify_only=False)
        self.files = {}
        self.lines = []
        for name, url in voice.URLS.items():
            payload = name.encode("ascii")
            src = self.cache / name if name == "silero_vad.onnx" else self.cache / "sense" / name
            src.write_bytes(payload)
            self.files[name] = src
            self.lines.append(f"{name} {len(payload)} {hashlib.sha256(payload).hexdigest()} {url}")
        self.index = self.root / "manifest.txt"
        self.index.write_text("\n".join(self.lines) + "\n", encoding="utf-8")
        blocker = patch.object(voice, "build_opener", side_effect=AssertionError("unexpected network access"))
        self.opener = blocker.start()
        self.addCleanup(blocker.stop)

    def prepare(self):
        output = io.StringIO()
        with patch.object(voice, "ASSETS", self.root), redirect_stdout(output):
            voice.prepare(self.args)
        return output.getvalue()

    def test_real_manifest(self):
        rows = voice.manifest()
        self.assertEqual(list(rows), ["model.int8.onnx", "tokens.txt", "silero_vad.onnx"])
        self.assertEqual(sum(row.size for row in rows.values()), 241753838)

    def test_manifest_rejects_wrong_names_counts_paths_sizes_and_sources(self):
        original = "\n".join(self.lines)
        for invalid in [
                original + "\n" + self.lines[0], "\n".join(self.lines[:-1]),
                "\n".join(reversed(self.lines)), original.replace("tokens.txt", "../tokens.txt", 1),
                original.replace("tokens.txt 10 ", "tokens.txt 0 "),
                original.replace("https://", "http://", 1),
                original.replace("huggingface.co/", "huggingface.co.example/"),
                original.replace("v6.3/", "main/"), original.replace("2365ba", "000000"),
                original.replace(self.lines[0].split(" ")[2], "bad-sha")]:
            with self.subTest(data=invalid[:20]):
                self.index.write_text(invalid, encoding="utf-8")
                with self.assertRaises(ValueError):
                    self.prepare()
                self.assertFalse(self.out.exists())

    def test_cache_and_verify_only(self):
        message = self.prepare()
        self.assertIn(f"-PntVoiceAssets={self.out.resolve()}", message)
        folder = self.out / "voice"
        self.assertEqual({path.name for path in folder.iterdir()}, set(self.files))
        for name, src in self.files.items():
            self.assertEqual((folder / name).read_bytes(), src.read_bytes())
        self.args.verify_only = True
        self.args.cache = None
        before = {path: path.stat().st_mtime_ns for path in folder.iterdir()}
        self.prepare()
        self.assertEqual(before, {path: path.stat().st_mtime_ns for path in folder.iterdir()})
        self.opener.assert_not_called()

    def test_verify_missing_has_no_side_effects(self):
        self.args.verify_only = True
        self.args.cache = None
        with self.assertRaisesRegex(ValueError, "missing assets"):
            self.prepare()
        self.assertFalse(self.out.exists())

    def test_bad_cache_publishes_nothing_and_never_downloads(self):
        for content in [b"short", b"X" * 15, b"Y" * 16, None]:
            target = self.files["silero_vad.onnx"]
            with self.subTest(content=content):
                if content is None:
                    target.unlink()
                else:
                    target.write_bytes(content)
                with self.assertRaises((ValueError, FileNotFoundError)):
                    self.prepare()
                self.assertFalse(self.out.exists())
                self.assertFalse(list(self.root.glob(".voice-*")))

    def test_valid_file_reused_corrupt_file_never_overwritten(self):
        folder = self.out / "voice"
        folder.mkdir(parents=True)
        existing = folder / "tokens.txt"
        self.files[existing.name].rename(existing)
        self.prepare()
        existing.write_bytes(b"corrupted!")
        with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
            self.prepare()
        self.assertEqual(existing.read_bytes(), b"corrupted!")

    def test_stray_items(self):
        for item in (self.out / "other", self.out / "voice" / "extra"):
            item.parent.mkdir(parents=True, exist_ok=True)
            item.write_bytes(b"unrelated")
            with self.assertRaisesRegex(ValueError, "unexpected"):
                self.prepare()
            self.assertEqual(item.read_bytes(), b"unrelated")
            item.unlink()

    def test_source_and_cache_protected(self):
        for out in (voice.ROOT, voice.ROOT / "android", voice.ROOT.parent,
                    self.cache, self.cache / "sense", self.root):
            with self.subTest(out=out), self.assertRaises(ValueError):
                self.args.out = out
                self.prepare()

    def test_reject_link(self):
        self.out.mkdir()
        link, target = self.out / "voice", self.cache / "sense"
        try:
            link.symlink_to(target, target_is_directory=True)
        except OSError as exc:
            if getattr(exc, "winerror", None) != 1314:
                raise
            # Windows without Developer Mode can exercise the same guard with
            # a directory junction. Both paths belong to this test's temp dir.
            from _winapi import CreateJunction
            CreateJunction(str(target), str(link))
        with self.assertRaises(ValueError):
            self.prepare()

    def test_reject_partial_http_response(self):
        self.args.cache = None
        self.opener.side_effect = None
        response = io.BytesIO(b"partial content")
        response.status = 206
        self.opener.return_value.open.return_value = response
        with self.assertRaisesRegex(ValueError, "HTTP 206"):
            self.prepare()
        self.assertTrue(response.closed)
        self.assertFalse(self.out.exists())

    def test_download_uses_only_pinned_urls_and_verifies_response(self):
        def download(request, timeout):
            self.assertGreater(timeout, 0)
            self.assertIn(request.full_url, voice.URLS.values())
            name = request.full_url.rsplit("/", 1)[1]
            f = io.BytesIO(name.encode("ascii"))
            f.status = 200
            return f
        self.args.cache = None
        self.opener.side_effect = None
        self.opener.return_value.open.side_effect = download
        self.prepare()
        self.assertEqual(self.opener.call_count, 3)
        handlers = [args[0] for args, _ in self.opener.call_args_list]
        self.assertIsInstance(handlers[0], voice.HuggingFaceRedirect)
        self.assertIsInstance(handlers[-1], voice.DirectOnly)
        for handler in handlers:
            for url in ("http://huggingface.co/asset", "https://unrelated.example/asset"):
                with self.assertRaises(ValueError):
                    handler.redirect_request(None, None, 302, "", {}, url)


if __name__ == "__main__":
    unittest.main()
