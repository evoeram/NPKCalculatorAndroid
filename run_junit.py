import subprocess, sys, io
sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding='utf-8')
tests = ['CalcTest', 'SolverTest', 'BrewTest', 'WegaTest', 'VpdTest', 'LabelParserTest']
all_ok = True
for t in tests:
    r = subprocess.run(['java', '-Dfile.encoding=UTF-8', '-cp', 'build/junit', t],
                       capture_output=True, encoding='utf-8', errors='replace')
    out = (r.stdout or '') + (r.stderr or '')
    fails = out.count('FAIL ') + out.lower().count('failures:')
    ok = r.returncode == 0 and 'FAIL ' not in out
    all_ok &= ok
    summary = [l for l in out.splitlines() if 'итог' in l.lower() or 'fail' in l.lower() or 'ok' == l.strip().lower()]
    print(t, ':', 'PASS' if ok else 'FAIL', '|', summary[-1] if summary else '')
    if not ok:
        print(out[-2500:])
print('ALL PASS' if all_ok else 'SOME FAILED')
