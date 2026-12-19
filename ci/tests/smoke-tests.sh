#!/usr/bin/env bash
set -Eeuo pipefail
: "${CI_CA_CERT:?test CA required}"
BASE=https://localhost:8443; HTTP=http://localhost:8080
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
request() { curl --noproxy '*' --max-time 15 -sS --cacert "$CI_CA_CERT" -D "$T/headers" -o "$T/body" -w '%{http_code}' "$@"; }
check() { [[ $1 == "$2" ]] || { echo "FAIL $3: expected $2 got $1" >&2; exit 1; }; echo "PASS $3 ($1)"; }
header() { grep -Eiq "$1" "$T/headers" || { echo "FAIL header: $1" >&2; exit 1; }; }
check "$(request "$BASE/api/health")" 200 health
python3 -c 'import json,sys; assert json.load(open(sys.argv[1]))["status"]=="UP"' "$T/body"
header '^Strict-Transport-Security: max-age=63072000'; header '^Cache-Control:.*no-store'
check "$(request "$BASE/")" 200 frontend; cp "$T/body" "$T/index"
header '^X-Content-Type-Options: nosniff'
check "$(request "$BASE/manifest.webmanifest")" 200 manifest
python3 -c 'import json,sys; assert json.load(open(sys.argv[1]))["name"]=="DocTrace"' "$T/body"
check "$(request "$BASE/sw.js")" 200 service_worker
header '^Content-Type:.*(javascript|ecmascript)'
check "$(request -H 'Accept: text/html' "$BASE/dashboard")" 200 spa; cmp "$T/index" "$T/body"
check "$(request -H 'Accept: text/html' "$BASE/login")" 200 spa_login; cmp "$T/index" "$T/body"
check "$(request -H 'Accept: text/html' "$BASE/nonexistent.js")" 404 missing_asset
check "$(request "$HTTP/dashboard?probe=1")" 302 redirect; header '^Location: https://localhost:8443/dashboard\?probe=1'
check "$(request -H 'X-Forwarded-Proto: https' "$HTTP/dashboard")" 302 spoofed_proxy
check "$(request "$HTTP/.well-known/acme-challenge/probe")" 200 acme; grep -qx doctrace-acme-ci "$T/body"
check "$(request --tlsv1.3 --tls-max 1.3 "$BASE/api/health")" 200 tls13
if curl --noproxy '*' -fsS --max-time 10 --cacert "$CI_CA_CERT" --tlsv1.2 --tls-max 1.2 "$BASE/api/health" >/dev/null 2>"$T/tls-error"; then echo 'FAIL TLS 1.2 accepted'; exit 1; else rc=$?; [[ $rc == 35 ]] || { echo "Unexpected curl error $rc"; exit 1; }; fi
echo 'PASS TLS 1.2 rejected'
# TLS trust must fail with default trust roots, not with a transport error.
if curl --noproxy '*' -fsS --max-time 10 "$BASE/api/health" >/dev/null 2>&1; then echo 'FAIL untrusted CA accepted'; exit 1; else rc=$?; [[ $rc == 60 ]] || { echo "Unexpected curl error $rc"; exit 1; }; fi
echo 'PASS untrusted certificate rejected'
check "$(request -H 'X-Forwarded-Host: invalid.example' -H 'X-Forwarded-Proto: http' "$BASE/auth/realms/doctrace/.well-known/openid-configuration")" 200 discovery
python3 -c 'import json,sys; assert json.load(open(sys.argv[1]))["issuer"]=="https://localhost:8443/auth/realms/doctrace"' "$T/body"
check "$(request "$BASE/api/auth/me")" 302 unauthenticated
header '^Location: https://localhost:8443/auth/realms/doctrace/protocol/openid-connect/auth\?'
header 'code_challenge_method=S256'
echo 'PASS OIDC redirection and PKCE S256'
