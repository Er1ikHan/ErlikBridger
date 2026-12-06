import json
import os
import sys
import tempfile
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from probe import run_probe

class ProbeTests(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.TemporaryDirectory(); self.root = Path(self.t.name)
        self.mod = self.root / 'mod.jar'; self.cli = self.root / 'cli.jar'; self.mc = self.root / 'mc.jar'
        for p in (self.mod,self.cli,self.mc): p.write_bytes(b'fixture')
        self.script = self.root / 'fakejava.py'
        self.java = self.root / ('fakejava.cmd' if os.name == 'nt' else 'fakejava')
    def tearDown(self): self.t.cleanup()
    def fake(self, body):
        if os.name == 'nt':
            self.script.write_text('from pathlib import Path\nimport sys\n'+body+'\n', encoding='utf-8')
            self.java.write_text(f'@echo off\n"{sys.executable}" "{self.script}" %*\n', encoding='utf-8')
        else:
            self.java.write_text('#!/usr/bin/env python3\nfrom pathlib import Path\nimport sys\n'+body+'\n', encoding='utf-8')
            self.java.chmod(0o755)
    def run_it(self): return run_probe(self.mod,self.cli,self.mc,self.root / 'report', str(self.java), 15)
    def test_issues_not_reported_as_success(self):
        self.fake("p=Path('config/retromod/verify-reports'); p.mkdir(parents=True); (p/'x.txt').write_text('Found 3 issue(s):')")
        r = self.run_it(); self.assertEqual(r['verification_issues'], 3); self.assertEqual(r['status'], 'needs_review'); self.assertTrue(r['input_unchanged'])
    def test_zero_is_not_runtime_verified(self):
        self.fake("p=Path('config/retromod/verify-reports'); p.mkdir(parents=True); (p/'x.txt').write_text('Found 0 issue(s):')")
        self.assertEqual(self.run_it()['status'], 'no_static_issues_reported_not_runtime_verified')
    def test_missing_report_is_inconclusive(self):
        self.fake('pass'); self.assertEqual(self.run_it()['status'], 'inconclusive_no_verification_count')
    def test_failed_transform_is_failure(self):
        self.fake('sys.exit(4)'); self.assertEqual(self.run_it()['status'], 'transform_failed')
    def test_existing_directory_never_overwritten(self):
        (self.root/'report').mkdir(); self.fake('pass')
        with self.assertRaises(FileExistsError): self.run_it()

if __name__ == '__main__': unittest.main()
