#!/usr/bin/env python3
"""Block CodeQL security severity >= 7.0 and unscored error-level results."""
import json, pathlib, sys
files=list(pathlib.Path(sys.argv[1]).rglob('*.sarif'))
if not files: raise SystemExit('No SARIF reports')
blocked=[]; count=0; runs=0
for file in files:
    for run in json.loads(file.read_text()).get('runs',[]):
        runs+=1
        rules={r['id']:r for r in run['tool']['driver'].get('rules',[])}
        for result in run.get('results',[]):
            count+=1
            rid=result.get('ruleId','unknown')
            rule=rules.get(rid,{})
            raw=rule.get('properties',{}).get('security-severity')
            level=result.get('level',rule.get('defaultConfiguration',{}).get('level','warning'))
            if (raw is not None and float(raw)>=7.0) or (raw is None and level=='error'):
                blocked.append(rid)
if not runs: raise SystemExit('No SARIF analysis runs')
print(f'SAST: {count} findings, {len(blocked)} blocking')
if blocked: print('Blocking rule IDs: '+', '.join(sorted(set(blocked)))); sys.exit(1)
