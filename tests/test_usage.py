import json
from pathlib import Path
import runpy
import tempfile
import unittest
from unittest.mock import patch

host = runpy.run_path(str(Path(__file__).resolve().parents[1] / "host/padline-status"))


class UsageTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.shell = self.root / "shell.json"
        self.usage = self.root / "usage"
        self.usage.mkdir()

    def fields(self):
        return host["usage_fields"](self.usage, self.shell)

    def write_limits(self, limits):
        (self.usage / "codex.json").write_text(json.dumps({
            "name": "Codex", "email": "private@example.com", "limits": limits}))

    def test_windows_and_reset(self):
        self.write_limits([{"label": "5h window", "percent": 0.125},
                           {"label": "Weekly (7-day)", "percent": 0.9,
                            "resetsAt": "2000-01-01T00:00:00Z"},
                           {"title": "Model", "percent": 1.2}])
        self.assertEqual(self.fields(), {12: "13 Codex 5h", 13: "0 Codex 7d",
                                         14: "100 Codex Model", 15: ""})

    def test_disabled_and_invalid_records(self):
        self.write_limits([{"percent": 1}])
        widget = {"id": "omarchy.agents", "providers": {"codex": {"enabled": False}}}
        self.shell.write_text(json.dumps({"bar": {"layout": {"right": [widget]}}}))
        (self.usage / "bad.json").write_text("{")
        (self.usage / "other.json").write_text('{"limits":[null,{},{"percent":-1}]}')
        self.assertFalse(any(self.fields().values()))

    def test_pages_and_removal(self):
        self.write_limits([{"percent": i / 10, "label": "長" * 30} for i in range(5)])
        with patch("time.monotonic", return_value=0):
            self.assertTrue(self.fields()[15].startswith("30 "))
        with patch("time.monotonic", return_value=12):
            fields = self.fields()
            self.assertEqual([fields[i] for i in range(13, 16)], [""] * 3)
            payload = host["clip"](fields[12])
            self.assertLessEqual(len(payload), 38)
            self.assertTrue(payload.decode().startswith("40 Codex 長"))
        self.write_limits([])
        self.assertFalse(any(self.fields().values()))
