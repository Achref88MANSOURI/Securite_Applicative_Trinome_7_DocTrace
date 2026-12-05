#!/usr/bin/env python3
"""Render test-only CLI and Keycloak realm. No production data."""
import argparse, json, pathlib, re, os
p=argparse.ArgumentParser()
p.add_argument('work', type=pathlib.Path)
p.add_argument('frontend', type=pathlib.Path)
a=p.parse_args()
w=a.work.resolve(); front=a.frontend.resolve()
if not (front/'index.html').is_file(): raise SystemExit('Frontend index.html missing')
password=os.environ['CI_TLS_PASSWORD']; reader=os.environ['CI_READER_PASSWORD']; denied=os.environ['CI_DENIED_PASSWORD']
for value in (password,reader,denied):
    if not re.fullmatch(r'[0-9a-f]{32,128}',value): raise SystemExit('Expected ephemeral hex passwords')
for path in (w,front):
    if not re.fullmatch(r'/[A-Za-z0-9_./-]+',str(path)): raise SystemExit('Unsupported path for CLI rendering')
base='https://localhost:8443'
realm={'realm':'doctrace','enabled':True,'sslRequired':'all','registrationAllowed':False,'resetPasswordAllowed':False,
       'roles':{'realm':[{'name':r} for r in ('ADMIN','READER','PUBLISHER','AUDITOR')]},
       'clients':[{'clientId':'doctrace-web','enabled':True,'publicClient':True,'protocol':'openid-connect','standardFlowEnabled':True,'directAccessGrantsEnabled':False,'serviceAccountsEnabled':False,'redirectUris':[base+'/api/*'],'webOrigins':[base],'attributes':{'pkce.code.challenge.method':'S256'}}],
       'users':[{'username':name,'enabled':True,'emailVerified':True,'firstName':'CI','lastName':'User','email':name+'@example.invalid','requiredActions':[], 'credentials':[{'type':'password','value':pw,'temporary':False}],'realmRoles':roles} for name,pw,roles in [('ci-reader',reader,['READER']),('ci-denied',denied,[])]]}
(w/'realm').mkdir(exist_ok=True)
(w/'realm'/'doctrace-realm.json').write_text(json.dumps(realm,indent=2)+'\n')
# Keycloak image UID 1000 must read import (runner-local generated fictitious users only).
(w/'realm').chmod(0o755); (w/'realm'/'doctrace-realm.json').chmod(0o644)
text=(pathlib.Path(__file__).resolve().parents[2]/'infrastructure/ci/wildfly.cli.in').read_text()
for k,v in {'KEYSTORE':str(w/'server.p12'),'TLS_PASSWORD':password,'FRONTEND':str(front),'ACME':str(w/'acme')}.items(): text=text.replace('@'+k+'@',v)
if re.search(r'@[A-Z_]+@',text): raise SystemExit('Unresolved CLI placeholder')
(w/'configure.cli').write_text(text)
