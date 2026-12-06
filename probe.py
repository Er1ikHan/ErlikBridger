#!/usr/bin/env python3
"""Run Retromod's offline transformer in an isolated temporary directory.

Diagnostic only: do not use a successful exit as evidence that the game works.
No transformed JAR is exported.
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path


def sha256(path):
    with path.open('rb') as f: return hashlib.file_digest(f, 'sha256').hexdigest()


def run_probe(mod, cli, mc, out, java='java', timeout=600):
    mod, cli, mc = (p.resolve(strict=True) for p in (mod, cli, mc))
    if not all(p.is_file() for p in (mod, cli, mc)): raise ValueError('Girdi yolları dosya olmalı')
    before = sha256(mod)
    out.mkdir(parents=True, exist_ok=False)
    with tempfile.TemporaryDirectory(prefix='mc-bridge-probe-') as tmp:
        tmp = Path(tmp)
        command = [java, '-Xmx1024m', '-jar', str(cli), 'transform', str(mod), '--target', '26.3',
                   '--mc-jar', str(mc), '--verify', '--output', str(tmp / 'translated.jar')]
        try:
            p = subprocess.run(command, cwd=tmp, capture_output=True, text=True, errors='replace', timeout=timeout)
            output, code, timed_out = p.stdout + '\n' + p.stderr, p.returncode, False
        except subprocess.TimeoutExpired as exc:
            def as_text(x): return x.decode('utf-8', 'replace') if isinstance(x, bytes) else (x or '')
            output, code, timed_out = as_text(exc.stdout) + '\n' + as_text(exc.stderr), None, True
        except OSError as exc:
            output, code, timed_out = f'Çalıştırma hatası: {exc}', None, False
        reports = sorted((tmp / 'config' / 'retromod' / 'verify-reports').glob('*.txt'))
        report = reports[0].read_text(encoding='utf-8', errors='replace') if len(reports) == 1 else ''
        match = re.search(r'Found\s+(\d+)\s+issue\(s\)', report)
        count = int(match.group(1)) if match else None
        if code != 0 or timed_out: outcome = 'transform_failed'
        elif count is None: outcome = 'inconclusive_no_verification_count'
        elif count > 0: outcome = 'needs_review'
        else: outcome = 'no_static_issues_reported_not_runtime_verified'
        result = {'target': '26.3', 'input': mod.name, 'input_sha256': before, 'cli_sha256': sha256(cli),
                  'minecraft_jar_sha256': sha256(mc), 'exit_code': code, 'timed_out': timed_out,
                  'verification_issues': count, 'status': outcome,
                  'input_unchanged': sha256(mod) == before,
                  'warning': 'Bu statik test; oyun içi çalışmayı, loader uyumluluğunu ve güvenliği doğrulamaz.'}
        (out / 'result.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        (out / 'transform.log').write_text(output, encoding='utf-8')
        if report: (out / 'verification.txt').write_text(report, encoding='utf-8')
    return result


def main():
    p = argparse.ArgumentParser(description='Retromod ile yalıtılmış statik dönüşüm testi; çevrilmiş JAR dışa aktarılmaz.')
    p.add_argument('--mod', type=Path, required=True); p.add_argument('--cli', type=Path, required=True)
    p.add_argument('--minecraft-jar', type=Path, required=True); p.add_argument('--report-dir', type=Path, required=True)
    p.add_argument('--java', default='java'); p.add_argument('--timeout', type=int, default=600)
    args = p.parse_args()
    try: result = run_probe(args.mod, args.cli, args.minecraft_jar, args.report_dir, args.java, args.timeout)
    except (OSError, ValueError) as exc: print(f'Hata: {exc}', file=sys.stderr); return 2
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result['status'] == 'no_static_issues_reported_not_runtime_verified' and result['input_unchanged'] else 1

if __name__ == '__main__': sys.exit(main())
