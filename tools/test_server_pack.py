import io
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from server_pack import EXCLUDE, OPTIONAL, REVIEW, export, hashes, resolve, scan


def archive(ids, deps="", nested=None):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        descriptor = "\n".join(f'[[mods]]\nmodId="{i}"\nversion="1.2.0"\n' for i in ids)
        z.writestr("META-INF/neoforge.mods.toml", descriptor + deps)
        if nested:
            z.writestr("META-INF/jarjar/metadata.json", json.dumps({"jars": [{"path": "nested.jar"}]}))
            z.writestr("nested.jar", nested)
    return buf.getvalue()


class ServerPackTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.mods = self.root / "game/mods"
        self.mods.mkdir(parents=True)
        self.hud = self.mods / "a.jar"
        self.hud.write_bytes(archive(["hud"]))
        self.index = self.mods / ".index"
        self.index.mkdir()
        h = hashes(self.hud)["sha512"]
        (self.index / "hud.pw.toml").write_text(f'side="client"\n[download]\nhash-format="sha512"\nhash="{h}"')

    def test_rename_export_and_stale_index(self):
        renamed = self.hud.rename(self.mods / "renamed.jar")
        lib = self.mods / "lib.jar"
        lib.write_bytes(archive(["common"], '[[dependencies.common]]\nmodId="hud"\nside="CLIENT"\n'))
        (self.mods / "off.jar.disabled").write_bytes(archive(["off"]))
        report = resolve(scan(self.mods.parent), {})
        out = self.root / "export"
        export(report, out)
        self.assertEqual(["lib.jar"], [p.name for p in (out / "mods").iterdir()])
        self.assertEqual(lib.read_bytes(), (out / "mods/lib.jar").read_bytes())
        self.assertIn("renamed.jar", (out / "client-only-mods.txt").read_text())
        self.assertTrue(renamed.is_file())
        with self.assertRaises(ValueError):
            export(report, out)
        renamed.write_bytes(archive(["replaced"]))
        self.assertEqual(REVIEW, next(r for r in scan(self.mods)["rows"] if r["filename"] == renamed.name)["status"])

    def test_excluded_required_dependency_and_hash_override(self):
        (self.mods / "tech.jar").write_bytes(archive(["tech"], '[[dependencies.tech]]\nmodId="hud"\nside="SERVER"\n'))
        report = resolve(scan(self.mods), {})
        self.assertIn("tech requires hud", report["issues"][0])
        with self.assertRaises(ValueError):
            export(report, self.root / "bad")
        self.assertFalse((self.root / "bad").exists())
        self.assertEqual([], resolve(report, {hashes(self.hud)["sha256"]: "Keep"})["issues"])

    def test_conflicting_manifest_preserves_jar(self):
        path = self.root / "example.mrpack"
        entry = {"path": "mods/old.jar", "env": {"server": "optional"}, "hashes": hashes(self.hud)}
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("modrinth.index.json", json.dumps({"files": [entry]}))
        row = scan(self.mods, path)["rows"][0]
        self.assertEqual(REVIEW, row["status"])
        self.assertTrue(row["include"])
        self.assertEqual({OPTIONAL, EXCLUDE}, {status for status, _ in row["signals"]})

    def test_nested_dependencies_and_changed_export(self):
        file = self.mods / "bundle.jar"
        file.write_bytes(archive(["one", "two"], nested=archive(["bundled"], '[[dependencies.bundled]]\nmodId="missing"\n')))
        report = resolve(scan(self.mods), {})
        self.assertIn("bundled requires missing", report["issues"][0])
        file.write_bytes(archive(["one", "two"]))
        report = resolve(scan(self.mods), {})
        file.write_bytes(archive(["changed"]))
        with self.assertRaises(ValueError):
            export(report, self.root / "stale")
        self.assertFalse((self.root / "stale").exists())

    def test_unreadable_jar_blocks_export_until_excluded(self):
        (self.mods / "broken.jar").write_bytes(b"bad")
        report = resolve(scan(self.mods), {})
        self.assertIn("Unreadable", report["issues"][0])
        self.assertFalse(resolve(report, {hashes(self.mods / "broken.jar")["sha256"]: "Exclude"})["issues"])

