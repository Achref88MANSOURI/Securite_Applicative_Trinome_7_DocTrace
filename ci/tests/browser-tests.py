#!/usr/bin/env python3
"""Real browser OIDC flow, test-only realm. No traces/screenshots containing tokens."""
import base64,hashlib,hmac,os,struct,sys,time
from playwright.sync_api import sync_playwright
BASE='https://localhost:8443'

class TestFailure(Exception): pass

def require(condition,message):
    if not condition: raise TestFailure(message)

def totp(secret,step):
    """RFC 6238: SHA1, six digits, a caller-selected 30-second counter."""
    digest=hmac.new(base64.b32decode(secret),struct.pack('>Q',step),hashlib.sha1).digest()
    offset=digest[-1]&15
    return f'{(struct.unpack(">I",digest[offset:offset+4])[0]&0x7fffffff)%1000000:06d}'

def fresh_step():
    # Prepare browser/password challenges BEFORE waiting; leave >=25s for OTP + replay.
    now=time.time(); remaining=30-now%30
    if remaining<25: time.sleep(remaining+0.25)
    return int(time.time()//30)

def password_challenge(browser,username,password):
    ctx=browser.new_context()
    page=ctx.new_page()
    page.goto(BASE+'/api/auth/me',wait_until='domcontentloaded')
    page.locator('#username').fill(username)
    page.locator('#password').fill(password)
    page.locator('#kc-login').click()
    page.locator('#otp').wait_for(state='visible')
    return ctx,page

def reject_otp(page,code):
    page.locator('#otp').fill(code)
    with page.expect_navigation(wait_until='domcontentloaded'):
        page.locator('#kc-login').click()
    page.locator('#otp[aria-invalid="true"]').wait_for(state='visible')
    require(page.locator('#otp').is_visible(),'Rejected OTP must leave the second-factor challenge active')

def check_negative_mfa(browser,secret):
    ctx,page=password_challenge(browser,'ci-reader',os.environ['CI_READER_PASSWORD'])
    try:
        # Browser fetch keeps real TLS validation through NSS. This context is discarded:
        # the new OIDC challenge may replace the pending application's login state.
        response=page.evaluate('''async () => {const r=await fetch('/api/auth/me',{redirect:'manual'});return {status:r.status,type:r.type}}''')
        require(response=={'status':0,'type':'opaqueredirect'},'Password alone granted API access')
        print('PASS password alone cannot establish an authenticated application session')
    finally:
        ctx.close()
    ctx,page=password_challenge(browser,'ci-reader',os.environ['CI_READER_PASSWORD'])
    try:
        step=fresh_step()
        nearby={totp(secret,step+i) for i in range(-2,3)}
        incorrect=next(f'{n:06d}' for n in range(100) if f'{n:06d}' not in nearby)
        reject_otp(page,incorrect)
        print('PASS incorrect OTP rejected')
        step=fresh_step()
        nearby={totp(secret,step+i) for i in range(3)}
        # Never-used codes from >=2 windows ago; avoid accidental six-digit collisions.
        expired=next(totp(secret,step-i) for i in range(2,10) if totp(secret,step-i) not in nearby)
        reject_otp(page,expired)
        print('PASS expired OTP rejected (unused past-window code)')
    finally:
        ctx.close()

def login_and_check_replay(browser,secret):
    used=set()
    for attempt in range(3):
        ctx,page=password_challenge(browser,'ci-reader',os.environ['CI_READER_PASSWORD'])
        replay,replay_page=password_challenge(browser,'ci-reader',os.environ['CI_READER_PASSWORD'])
        keep=False
        try:
            step=fresh_step(); code=totp(secret,step)
            if code in used: continue
            page.locator('#otp').fill(code)
            page.locator('#kc-login').click()
            page.wait_for_url(BASE+'/api/auth/me',timeout=30000)
            used.add(code)
            if int(time.time()//30)!=step: continue
            reject_otp(replay_page,code)
            # A replay rejected after a rollover could merely be expired. Repeat ONLY
            # that timing-ambiguous case, never an accepted replay or security failure.
            if int(time.time()//30)!=step: continue
            print('PASS valid OTP accepted; same OTP rejected in a separate login within its valid window')
            keep=True
            return ctx,page
        finally:
            replay.close()
            if not keep: ctx.close()
    raise TestFailure('Could not complete OTP/replay verification within one TOTP window')

def run_browser_tests():
  with sync_playwright() as p:
    browser=p.chromium.launch()
    try:
        login_context=browser.new_context()
        login_page=login_context.new_page()
        login_page.goto(BASE+'/login',wait_until='domcontentloaded')
        login_page.get_by_role('heading',name='Welcome to DocTrace').wait_for()
        require(login_page.get_by_role('link',name='Sign in with Keycloak').get_attribute('href')=='/api/auth/login',
                'Login page must start the server-side OIDC flow')
        login_context.close()
        print('PASS login route and server-side OIDC entry point')
        # No ignore_https_errors; CI CA imported into NSS.
        secret=os.environ['CI_READER_TOTP_SECRET']
        check_negative_mfa(browser,secret)
        ctx,page=login_and_check_replay(browser,secret)
        me=page.evaluate('''async () => {const r=await fetch('/api/auth/me',{redirect:'manual'});return {status:r.status,body:await r.json()}}''')
        require(me['status']==200,'Authenticated /api/auth/me failed')
        info=me['body']; require('READER' in info.get('roles',[]),'Missing READER role')
        cookies=ctx.cookies(BASE+'/api/')
        session=next((c for c in cookies if c['name']=='JSESSIONID'),None)
        require(session and session['secure'] and session['httpOnly'] and session['sameSite']=='Lax','Session cookie flags incorrect')
        print('PASS OIDC browser login, role READER and cookie flags')
        # Fetch from browser context so origin / fetch metadata follow actual client semantics.
        statuses=page.evaluate('''async () => {
          const csrf = await fetch('/api/auth/csrf');
          if (!csrf.ok) return {csrf:csrf.status};
          const {csrfToken} = await csrf.json();
          const send = async (headers) => (await fetch('/api/auth/logout', {method:'POST',headers,redirect:'manual'})).status;
          const missing=await send({});
          const invalid=await send({'X-DocTrace-CSRF':'A'.repeat(43)});
          const valid=await send({'X-DocTrace-CSRF':csrfToken});
          return {csrf:csrf.status,missing,invalid,valid};
        }''')
        require(statuses=={'csrf':200,'missing':403,'invalid':403,'valid':200},f'CSRF status mismatch: {statuses}')
        print('PASS CSRF missing/invalid rejected, valid accepted (logout resource, not full logout)')
        missing=page.evaluate('''async () => {const r=await fetch('/api/nonexistent-ci-route',{redirect:'manual',headers:{Accept:'text/html'}});return {status:r.status,body:await r.text()}}''')
        require(missing['status']==404,'Unknown authenticated API route should be 404')
        require('<div id="root"' not in missing['body'],'API returned SPA')
        ctx.close()
        denied,page=password_challenge(browser,'ci-denied',os.environ['CI_DENIED_PASSWORD'])
        page.locator('#otp').fill(totp(os.environ['CI_DENIED_TOTP_SECRET'],fresh_step()))
        with page.expect_response(lambda r: r.url.startswith(BASE+'/api/auth/me') and r.status==403,timeout=30000):
            page.locator('#kc-login').click()
        print('PASS authenticated user without application role denied')
        denied.close()
    finally:
        browser.close()

if __name__=='__main__':
    try:
        run_browser_tests()
    except Exception as error:
        # Playwright tracebacks can contain login action URLs / OIDC codes. No raw dump.
        detail=str(error) if isinstance(error,TestFailure) else type(error).__name__
        print('FAIL browser security checks: '+detail,file=sys.stderr)
        raise SystemExit(1)
