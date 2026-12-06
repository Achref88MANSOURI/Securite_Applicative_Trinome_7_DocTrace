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
reader_otp=os.environ['CI_READER_TOTP_SECRET']; denied_otp=os.environ['CI_DENIED_TOTP_SECRET']
for value in (reader_otp,denied_otp):
    if not re.fullmatch(r'[A-Z2-7]{32}',value): raise SystemExit('Expected ephemeral Base32 TOTP secrets')
if reader_otp==denied_otp: raise SystemExit('Test users must have distinct TOTP secrets')
for path in (w,front):
    if not re.fullmatch(r'/[A-Za-z0-9_./-]+',str(path)): raise SystemExit('Unsupported path for CLI rendering')
base='https://localhost:8443'
realm={'realm':'doctrace','enabled':True,'sslRequired':'all','registrationAllowed':False,'resetPasswordAllowed':False,
       'passwordPolicy':'hashAlgorithm(argon2) and hashIterations(5)',
       'otpPolicyType':'totp','otpPolicyAlgorithm':'HmacSHA1','otpPolicyDigits':6,
       'otpPolicyPeriod':30,'otpPolicyLookAheadWindow':0,'otpPolicyCodeReusable':False,
       'browserFlow':'ci-browser',
       'authenticationFlows':[
           {'alias':'ci-browser','providerId':'basic-flow','topLevel':True,'builtIn':False,
            'authenticationExecutions':[{'flowAlias':'ci-password-totp','authenticatorFlow':True,'requirement':'REQUIRED','priority':10}]},
           {'alias':'ci-password-totp','providerId':'basic-flow','topLevel':False,'builtIn':False,
            'authenticationExecutions':[
                {'authenticator':'auth-username-password-form','authenticatorFlow':False,'requirement':'REQUIRED','priority':10},
                {'authenticator':'auth-otp-form','authenticatorFlow':False,'requirement':'REQUIRED','priority':20}]}],
       'roles':{'realm':[{'name':r} for r in ('ADMIN','READER','PUBLISHER','AUDITOR')]},
       'clients':[{'clientId':'doctrace-web','enabled':True,'publicClient':True,'protocol':'openid-connect','standardFlowEnabled':True,'directAccessGrantsEnabled':False,'serviceAccountsEnabled':False,'redirectUris':[base+'/api/*'],'webOrigins':[base],'attributes':{'pkce.code.challenge.method':'S256'}}],
       'users':[{'id':name,'username':name,'enabled':True,'emailVerified':True,'firstName':'CI','lastName':'User','email':name+'@example.invalid','requiredActions':[],
                 'credentials':[{'type':'password','value':pw,'temporary':False},
                     {'type':'otp','userLabel':'CI TOTP',
                      'credentialData':json.dumps({'subType':'totp','digits':6,'counter':0,'period':30,'algorithm':'HmacSHA1','secretEncoding':'BASE32'}),
                      'secretData':json.dumps({'value':secret})}],
                 'realmRoles':roles} for name,pw,secret,roles in [('ci-reader',reader,reader_otp,['READER']),('ci-denied',denied,denied_otp,[])]]}
(w/'realm').mkdir(exist_ok=True)
(w/'realm'/'doctrace-realm.json').write_text(json.dumps(realm,indent=2)+'\n')
# Keycloak image UID 1000 must read import (runner-local generated fictitious users only).
(w/'realm').chmod(0o755); (w/'realm'/'doctrace-realm.json').chmod(0o644)
text=(pathlib.Path(__file__).resolve().parents[2]/'ci/deployment/wildfly.cli.in').read_text()
for k,v in {'KEYSTORE':str(w/'server.p12'),'TLS_PASSWORD':password,'FRONTEND':str(front),'ACME':str(w/'acme')}.items(): text=text.replace('@'+k+'@',v)
if re.search(r'@[A-Z_]+@',text): raise SystemExit('Unresolved CLI placeholder')
(w/'configure.cli').write_text(text)
