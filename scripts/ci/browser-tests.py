#!/usr/bin/env python3
"""Real browser OIDC flow, test-only realm. No traces/screenshots containing tokens."""
import os,re
from playwright.sync_api import sync_playwright
BASE='https://localhost:8443'

def require(condition,message):
    if not condition: raise AssertionError(message)

with sync_playwright() as p:
    browser=p.chromium.launch()
    try:
        # No ignore_https_errors; CI CA imported into NSS.
        ctx=browser.new_context()
        page=ctx.new_page()
        page.goto(BASE+'/api/auth/me',wait_until='domcontentloaded')
        page.locator('#username').fill('ci-reader')
        page.locator('#password').fill(os.environ['CI_READER_PASSWORD'])
        page.locator('#kc-login').click()
        page.wait_for_url(BASE+'/api/auth/me',timeout=30000)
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
        denied=browser.new_context(); page=denied.new_page()
        page.goto(BASE+'/api/auth/me',wait_until='domcontentloaded')
        page.locator('#username').fill('ci-denied')
        page.locator('#password').fill(os.environ['CI_DENIED_PASSWORD'])
        with page.expect_response(lambda r: r.url.startswith(BASE+'/api/auth/me') and r.status==403,timeout=30000):
            page.locator('#kc-login').click()
        print('PASS authenticated user without application role denied')
        denied.close()
    finally:
        browser.close()
