#!/usr/bin/env bash
# Disposable GitHub-hosted Linux runner ONLY. Never execute on AWS.
set -Eeuo pipefail
umask 077
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted ]] || { echo 'GitHub-hosted runner required'; exit 1; }
[[ $# == 3 ]] || { echo 'Usage: run-integration.sh VERSION WAR FRONTEND_DIST'; exit 2; }
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
NAME="doctrace-ci-${GITHUB_RUN_ID}-${GITHUB_RUN_ATTEMPT}"
LOG_DIR="$RUNNER_TEMP/doctrace-reports"; mkdir -p "$LOG_DIR"
STAGE=initialization; WORK=''; WF_PID=''; KC_STARTED=false
printf 'DocTrace integration diagnostics\n' > "$LOG_DIR/diagnostics.txt"
progress() { STAGE=$1; printf 'STEP %s\n' "$STAGE" | tee -a "$LOG_DIR/diagnostics.txt"; }
# Only allowlisted error codes/classes and fixed messages leave the private work dir.
# Never print commands, environment values, raw logs, certificates or token responses.
diagnose() {
  [[ -f $1 ]] || return 0
  python3 - "$1" <<'PYDIAG' | tee -a "$LOG_DIR/diagnostics.txt"
import pathlib,re,sys
text=pathlib.Path(sys.argv[1]).read_text(errors='replace')
codes=set(re.findall(r'\b(?:SEC_ERROR_[A-Z_]+|PR_[A-Z_]+_ERROR|WFLY[A-Z0-9]{4,}|(?:java|javax|org\.jboss|org\.wildfly)\.[A-Za-z0-9_.]+(?:Exception|Error))\b',text))
for code in sorted(codes): print('DIAGNOSTIC '+code)
for phrase in ('Permission denied','Access is denied','No such file or directory','Read-only file system','Connection refused','timed out'):
    if phrase.lower() in text.lower(): print('DIAGNOSTIC '+phrase)
PYDIAG
}
checked() {
  local step=$1 rc; shift
  progress "$step"
  if "$@" > "$WORK/command.log" 2>&1; then
    printf 'OK %s\n' "$step" | tee -a "$LOG_DIR/diagnostics.txt"
  else
    rc=$?; diagnose "$WORK/command.log"
    return "$rc"
  fi
}
on_error() {
  local rc=$? line=$1
  printf 'FAIL stage=%s line=%s exit=%s\n' "$STAGE" "$line" "$rc" | tee -a "$LOG_DIR/diagnostics.txt" >&2
  exit "$rc"
}
cleanup() {
  local rc=$?
  trap - ERR EXIT
  set +e
  printf 'RESULT stage=%s exit=%s\n' "$STAGE" "$rc" >> "$LOG_DIR/diagnostics.txt"
  if [[ -n $WF_PID ]]; then kill "$WF_PID" 2>/dev/null || true; wait "$WF_PID" 2>/dev/null || true; fi
  if [[ $KC_STARTED == true ]]; then docker logs "$NAME" > "$WORK/keycloak.log" 2>&1; docker rm -f "$NAME" >/dev/null 2>&1; fi
  if (( rc != 0 )) && [[ -n $WORK ]]; then
    for log in wildfly keycloak cli deploy; do diagnose "$WORK/$log.log"; done
  fi
  if [[ -n $WORK ]]; then rm -rf -- "$WORK"; fi
  exit "$rc"
}
trap 'on_error "$LINENO"' ERR
trap cleanup EXIT
VERSION=$1; WAR=$(realpath "$2"); FRONT=$(realpath "$3")
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+\.Final$ && -f $WAR && -f $FRONT/index.html ]]
WORK=$(mktemp -d "${RUNNER_TEMP}/doctrace-ci.XXXXXXXX")
progress ephemeral-certificates
export CI_TLS_PASSWORD=$(openssl rand -hex 24)
export CI_READER_PASSWORD=$(openssl rand -hex 24)
export CI_DENIED_PASSWORD=$(openssl rand -hex 24)
export OIDC_PROVIDER_URL=https://localhost:8443/auth/realms/doctrace
for secret in "$CI_TLS_PASSWORD" "$CI_READER_PASSWORD" "$CI_DENIED_PASSWORD"; do echo "::add-mask::$secret"; done
# A real trust chain, unique to this job. No -k / trust-all.
openssl req -x509 -newkey rsa:3072 -nodes -sha256 -days 2 -subj '/CN=DocTrace ephemeral CI CA' -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign,cRLSign' -keyout "$WORK/ca.key" -out "$WORK/ca.crt" 2>/dev/null
openssl req -new -newkey rsa:2048 -nodes -subj '/CN=localhost' -keyout "$WORK/server.key" -out "$WORK/server.csr" 2>/dev/null
printf '%s\n' 'subjectAltName=DNS:localhost,IP:127.0.0.1' 'basicConstraints=critical,CA:FALSE' 'keyUsage=critical,digitalSignature,keyEncipherment' 'extendedKeyUsage=serverAuth' > "$WORK/server.ext"
openssl x509 -req -in "$WORK/server.csr" -CA "$WORK/ca.crt" -CAkey "$WORK/ca.key" -CAcreateserial -days 2 -sha256 -extfile "$WORK/server.ext" -out "$WORK/server.crt" 2>/dev/null
openssl pkcs12 -export -in "$WORK/server.crt" -inkey "$WORK/server.key" -certfile "$WORK/ca.crt" -name doctrace-ci -out "$WORK/server.p12" -passout env:CI_TLS_PASSWORD
# Java OIDC backchannel and browser use the test CA, never production secrets.
progress java-truststore-copy
cp "$JAVA_HOME/lib/security/cacerts" "$WORK/truststore"
if [[ -w $WORK/truststore ]]; then
  echo 'INFO java-truststore-copy writable=yes'
else
  echo 'INFO java-truststore-copy writable=no'
fi | tee -a "$LOG_DIR/diagnostics.txt"
# A copied tool-cache cacerts may retain read-only mode; only our copy is writable.
chmod u+rw "$WORK/truststore"
checked java-ca-import keytool -importcert -noprompt -alias doctrace-ci-ca -file "$WORK/ca.crt" -keystore "$WORK/truststore" -storepass changeit
checked java-ca-verification keytool -list -alias doctrace-ci-ca -keystore "$WORK/truststore" -storepass changeit
export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$WORK/truststore -Djavax.net.ssl.trustStorePassword=changeit"
# Use the NSS tool from libnss3-tools, with a fresh DB isolated from the runner HOME.
# The same HOME is passed to Chromium below; no global trust store is changed.
progress nss-prerequisites
BROWSER_HOME="$WORK/browser-home"
BROWSER_CACHE=${PLAYWRIGHT_BROWSERS_PATH:-$HOME/.cache/ms-playwright}
NSS_DB="sql:$BROWSER_HOME/.pki/nssdb"
mkdir -p "$BROWSER_HOME/.pki/nssdb"
[[ -x /usr/bin/certutil ]]
checked nss-initialization /usr/bin/certutil -N --empty-password -d "$NSS_DB" </dev/null
checked nss-ca-import /usr/bin/certutil -A -a -d "$NSS_DB" -n 'DocTrace CI CA' -t 'C,,' -i "$WORK/ca.crt" </dev/null
checked nss-ca-verification /usr/bin/certutil -L -d "$NSS_DB" -n 'DocTrace CI CA'
progress render-configuration
mkdir "$WORK/acme"; printf 'doctrace-acme-ci\n' > "$WORK/acme/probe"; chmod 644 "$WORK/acme/probe"
python3 "$ROOT/scripts/ci/render-config.py" "$WORK" "$FRONT"
# Host network: Keycloak listens ONLY on runner loopback; start-dev only for tests.
# Docker daemon mounts the realm dir directly; it need not traverse the 0700 parent.
checked keycloak-start docker run -d --name "$NAME" --network host \
  -e KC_HTTP_HOST=127.0.0.1 -e KC_HTTP_PORT=8180 \
  -e KC_HOSTNAME=https://localhost:8443/auth -e KC_HOSTNAME_STRICT=true \
  -e KC_PROXY_HEADERS=xforwarded -e KC_PROXY_TRUSTED_ADDRESSES=127.0.0.1/32 \
  -e KC_CACHE=local \
  -v "$WORK/realm:/opt/keycloak/data/import:ro" \
  "quay.io/keycloak/keycloak:$(tr -d '\r\n' < "$ROOT/infrastructure/ci/keycloak-version.txt")" start-dev --import-realm
KC_STARTED=true
# Download same WildFly version as production or candidate.
# Strict release checksum validation using GitHub asset SHA-256 digest (required).
progress wildfly-download
python3 "$ROOT/scripts/ci/download-wildfly.py" "$VERSION" "$WORK/wildfly.tar.gz"
tar -xzf "$WORK/wildfly.tar.gz" -C "$WORK"
WF="$WORK/wildfly-$VERSION"
progress wildfly-start
"$WF/bin/standalone.sh" -b 127.0.0.1 -bmanagement 127.0.0.1 > "$WORK/wildfly.log" 2>&1 &
WF_PID=$!
cli() { "$WF/bin/jboss-cli.sh" --connect "$@"; }
wait_for() { local attempts=$1; shift; for ((i=0;i<attempts;i++)); do if "$@"; then return 0; fi; sleep 2; done; echo 'Readiness timeout' >&2; return 1; }
ready_wf() { cli --command=':read-attribute(name=server-state)' 2>/dev/null | grep -q '"running"'; }
ready_kc() { curl -fsS --max-time 3 -H 'X-Forwarded-Proto: https' -H 'X-Forwarded-Host: localhost' -H 'X-Forwarded-Port: 8443' http://127.0.0.1:8180/realms/doctrace/.well-known/openid-configuration >/dev/null 2>&1; }
progress wildfly-readiness
wait_for 90 ready_wf
progress keycloak-readiness
wait_for 120 ready_kc
# CLI file contains only ephemeral passwords; do not print it or upload it.
progress wildfly-configuration
cli --file="$WORK/configure.cli" > "$WORK/cli.log" 2>&1
progress wildfly-reload
cli --command=':reload' >/dev/null
wait_for 90 ready_wf
progress war-deployment
cli --command="deploy $WAR --name=doctrace-api.war --runtime-name=doctrace-api.war" > "$WORK/deploy.log" 2>&1
export CI_CA_CERT="$WORK/ca.crt"
progress https-health
wait_for 60 curl -fsS --max-time 5 --cacert "$CI_CA_CERT" https://localhost:8443/api/health
progress smoke-tests
bash "$ROOT/scripts/ci/smoke-tests.sh" | tee "$LOG_DIR/smoke.txt"
progress browser-tests
HOME="$BROWSER_HOME" PLAYWRIGHT_BROWSERS_PATH="$BROWSER_CACHE" python3 "$ROOT/scripts/ci/browser-tests.py" | tee "$LOG_DIR/browser.txt"
progress complete
# The application itself is never rebuilt or altered by this job.
