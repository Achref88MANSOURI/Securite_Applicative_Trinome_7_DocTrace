#!/usr/bin/env python3
"""Require a GitHub release asset SHA-256 digest; fail closed if absent."""
import hashlib,json,os,pathlib,re,sys,urllib.request
version,dest=sys.argv[1:]
if not re.fullmatch(r'\d+\.\d+\.\d+\.Final',version): raise SystemExit('Invalid WildFly version')
headers={'Accept':'application/vnd.github+json','User-Agent':'DocTrace-CI'}
# Public releases: no token needed; don't send credentials to redirected hosts.
req=urllib.request.Request(f'https://api.github.com/repos/wildfly/wildfly/releases/tags/{version}',headers=headers)
with urllib.request.urlopen(req,timeout=30) as r: release=json.load(r)
name=f'wildfly-{version}.tar.gz'
asset=next((a for a in release['assets'] if a['name']==name),None)
if not asset: raise SystemExit('WildFly release asset unavailable')
digest=asset.get('digest') or ''
if not re.fullmatch(r'sha256:[0-9a-f]{64}',digest): raise SystemExit('No official asset SHA-256 digest. Supply a separately verified digest in a reviewed change.')
url=f'https://github.com/wildfly/wildfly/releases/download/{version}/{name}'
if asset['browser_download_url']!=url: raise SystemExit('Unexpected download URL')
h=hashlib.sha256(); path=pathlib.Path(dest)
try:
    with urllib.request.urlopen(url,timeout=60) as r,path.open('wb') as f:
        while block:=r.read(1024*1024): h.update(block);f.write(block)
    if h.hexdigest()!=digest.split(':')[1]: raise ValueError('WildFly SHA-256 mismatch')
except BaseException:
    path.unlink(missing_ok=True);raise
print(f'WildFly {version}: SHA-256 verified against GitHub release metadata')
