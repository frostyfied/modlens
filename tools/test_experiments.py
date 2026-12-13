import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import experiments as lab


class ExperimentTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.instance = self.root / "instances" / "pack"
        self.game = self.instance / ".minecraft"
        self.world = self.game / "saves" / "fixture"
        self.world.mkdir(parents=True)
        (self.world / "level.dat").write_bytes(b"fixture")
        (self.game / "mods").mkdir()
        for mod_id, dependency in [("modlens", None), ("lib", None), ("consumer", "lib")]:
            with zipfile.ZipFile(self.game / "mods" / (mod_id + ".jar"), "w") as jar:
                descriptor = f'[[mods]]\nmodId="{mod_id}"\nversion="1"\n'
                if dependency:
                    descriptor += f'[[dependencies.{mod_id}]]\nmodId="{dependency}"\ntype="required"\n'
                jar.writestr("META-INF/neoforge.mods.toml", descriptor)
        self.output = self.root / "report"
        self.command = ["run", str(self.instance), "fixture", "--out", str(self.output),
                        "--disable", "lib", "--pairs", "1", "--seconds", "5"]

    def cli(self, args):
        with patch.object(sys, "argv", ["experiments.py", *args]), contextlib.redirect_stdout(io.StringIO()):
            return lab.main()

    def success(self, command):
        trial = self.instance.parent / command[-1] / ".minecraft"
        job = json.loads((trial / "modlens-job.json").read_text())
        lab.write_json(trial / "modlens-result.json", {
            "benchmarkId": job["config"]["benchmarkId"], "avgFps": 100, "durationMs": 5000,
            "evidence": {"p99FrameMs": 14}, "p95Mspt": 30, "generatedChunks": 5,
            "renderFrameCount": 500, "serverTickCount": 100})
        return None

    def test_paired_isolation_resume_and_release_gate(self):
        before = lab.inventory(self.game)
        with patch.object(lab.subprocess, "Popen", side_effect=self.success) as launch:
            self.cli(self.command)
            self.cli([*self.command, "--resume"])
            self.assertEqual(launch.call_count, 2)
        rows = json.loads((self.output / "runs.json").read_text())
        self.assertEqual(["consumer.jar", "lib.jar"], rows[1]["disabled"])
        self.assertEqual(before, lab.inventory(self.game))
        self.assertEqual(0, self.cli(["gate", str(self.output), "--max-frame-p99", "15"]))
        self.assertEqual(1, self.cli(["gate", str(self.output), "--max-frame-p99", "12"]))
        (self.world / "level.dat").write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "Resume"):
            self.cli([*self.command, "--resume"])

    def test_preflight_detects_missing_dependency(self):
        info = lab.inventory(self.game)
        del info["mods"]["lib.jar"]
        self.assertTrue(any("consumer requires lib" in issue for issue in lab.preflight(info, "SERVER")))

    def test_forge_descriptor_and_optional_dependency(self):
        with zipfile.ZipFile(self.game / "mods" / "forgeconsumer.jar", "w") as jar:
            jar.writestr("META-INF/mods.toml", """
                [[mods]]
                modId = "forgeconsumer"
                version = "1"
                [[dependencies.forgeconsumer]]
                modId = "forge"
                mandatory = true
                [[dependencies.forgeconsumer]]
                modId = "absent"
                mandatory = false
            """)
        snapshot = lab.inventory(self.game)
        self.assertEqual(["forgeconsumer"], snapshot["mods"]["forgeconsumer.jar"]["ids"])
        self.assertEqual([], lab.preflight(snapshot, "SERVER"))

    def test_numeric_version_boundaries(self):
        self.assertTrue(lab.numeric_range("2.0", "[1,2.0]"))
        self.assertFalse(lab.numeric_range("2.0", "[1,2)"))
        self.assertIsNone(lab.numeric_range("2.0-beta", "[1,2]"))

    def test_snapshot_diff(self):
        left = {"config/a.toml": "a", "mods/b.jar": "b"}
        right = {"config/a.toml": "c", "mods/d.jar": "d"}
        self.assertEqual(lab.differences(left, right), {
            "config/a.toml": ["a", "c"], "mods/b.jar": ["b", None], "mods/d.jar": [None, "d"]})

    def test_preview_and_agent_protection(self):
        self.cli([*self.command, "--preview"])
        self.assertFalse(self.output.exists())
        with self.assertRaisesRegex(ValueError, "measurement agent"):
            lab.disabled_group(lab.inventory(self.game)["mods"], ["modlens"])

    def test_crash_isolation_matches_only_same_signature(self):
        def launch(command):
            game = self.instance.parent / command[-1] / ".minecraft"
            if (game / "mods" / "consumer.jar").exists():
                crash = game / "crash-reports" / "crash.txt"
                crash.parent.mkdir()
                crash.write_text("expected fault", encoding="utf8")
                return None
            return self.success(command)
        with patch.object(lab.subprocess, "Popen", side_effect=launch):
            self.cli([*self.command, "--disable", "consumer", "--signature", "expected fault"])
        self.assertEqual(["consumer"], json.loads((self.output / "isolation.json").read_text())["enabledCandidates"])


if __name__ == "__main__":
    unittest.main()

