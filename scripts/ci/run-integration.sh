#!/usr/bin/env bash
# Disposable GitHub-hosted Linux runner ONLY. Never execute on AWS.
set -Eeuo pipefail
umask 077
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted ]] || { echo 'GitHub-hosted runner required'; exit 1; }
[[ $# == 3 ]] || { echo 'Usage: run-integration.sh VERSION WAR FRONTEND_DIST'; exit 2; }
VERSION=$1; WAR=$(realpath "$2"); FRONT=$(realpath "$3")
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+\.Final$ && -f $WAR && -f $FRONT/index.html ]]
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d "${RUNNER_TEMP}/doctrace-ci.XXXXXXXX")
NAME="doctrace-ci-${GITHUB_RUN_ID}-${GITHUB_RUN_ATTEMPT}"
LOG_DIR="$RUNNER_TEMP/doctrace-reports"; mkdir -p "$LOG_DIR"
WF_PID=''; KC_STARTED=false
cleanup() {
  local rc=$?
  trap - EXIT
  if [[ -n $WF_PID ]]; then kill "$WF_PID" 2>/dev/null || true; wait "$WF_PID" 2>/dev/null || true; fi
  if [[ $KC_STARTED == true ]]; then docker logs "$NAME" > "$LOG_DIR/keycloak.log" 2>&1 || true; docker rm -f "$NAME" >/dev/null 2>&1 || true; fi
  rm -rf -- "$WORK"
  exit "$rc"
}
trap cleanup EXIT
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
cp "$JAVA_HOME/lib/security/cacerts" "$WORK/truststore"
keytool -importcert -noprompt -alias doctrace-ci-ca -file "$WORK/ca.crt" -keystore "$WORK/truststore" -storepass changeit >/dev/null
export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$WORK/truststore -Djavax.net.ssl.trustStorePassword=changeit"
# Chromium on Linux uses the user's NSS trust database.
mkdir -p "$HOME/.pki/nssdb"
if [[ ! -e $HOME/.pki/nssdb/cert9.db ]]; then certutil -N --empty-password -d "sql:$HOME/.pki/nssdb"; fi
certutil -A -d "sql:$HOME/.pki/nssdb" -n 'DocTrace CI CA' -t 'C,,' -i "$WORK/ca.crt"
mkdir "$WORK/acme"; printf 'doctrace-acme-ci\n' > "$WORK/acme/probe"; chmod 644 "$WORK/acme/probe"
python3 "$ROOT/scripts/ci/render-config.py" "$WORK" "$FRONT"
# Host network: Keycloak listens ONLY on runner loopback; start-dev only for tests.
# Docker daemon mounts the realm dir directly; it need not traverse the 0700 parent.
docker run -d --name "$NAME" --network host \
  -e KC_HTTP_HOST=127.0.0.1 -e KC_HTTP_PORT=8180 \
  -e KC_HOSTNAME=https://localhost:8443/auth -e KC_HOSTNAME_STRICT=true \
  -e KC_PROXY_HEADERS=xforwarded -e KC_PROXY_TRUSTED_ADDRESSES=127.0.0.1/32 \
  -e KC_CACHE=local \
  -v "$WORK/realm:/opt/keycloak/data/import:ro" \
  "quay.io/keycloak/keycloak:$(tr -d '\r\n' < "$ROOT/infrastructure/ci/keycloak-version.txt")" start-dev --import-realm >/dev/null
KC_STARTED=true
# Download same WildFly version as production or candidate.
# Strict release checksum validation using GitHub asset SHA-256 digest (required).
python3 "$ROOT/scripts/ci/download-wildfly.py" "$VERSION" "$WORK/wildfly.tar.gz"
tar -xzf "$WORK/wildfly.tar.gz" -C "$WORK"
WF="$WORK/wildfly-$VERSION"
"$WF/bin/standalone.sh" -b 127.0.0.1 -bmanagement 127.0.0.1 > "$LOG_DIR/wildfly.log" 2>&1 &
WF_PID=$!
cli() { "$WF/bin/jboss-cli.sh" --connect "$@"; }
wait_for() { local attempts=$1; shift; for ((i=0;i<attempts;i++)); do if "$@"; then return 0; fi; sleep 2; done; echo 'Readiness timeout' >&2; return 1; }
ready_wf() { cli --command=':read-attribute(name=server-state)' 2>/dev/null | grep -q '"running"'; }
ready_kc() { curl -fsS --max-time 3 -H 'X-Forwarded-Proto: https' -H 'X-Forwarded-Host: localhost' -H 'X-Forwarded-Port: 8443' http://127.0.0.1:8180/realms/doctrace/.well-known/openid-configuration >/dev/null 2>&1; }
wait_for 90 ready_wf
wait_for 120 ready_kc
# CLI file contains only ephemeral passwords; do not print it or upload it.
if ! cli --file="$WORK/configure.cli" > "$WORK/cli.log" 2>&1; then
  echo 'CLI configuration failed; inspect the sanitized output:' >&2
  python3 - "$WORK/cli.log" <<'PYLOG'
import os,pathlib,sys
s=pathlib.Path(sys.argv[1]).read_text(errors='replace')
for name in ('CI_TLS_PASSWORD','CI_READER_PASSWORD','CI_DENIED_PASSWORD'):
    s=s.replace(os.environ[name],'[REDACTED]')
print(s[-12000:])
PYLOG
  exit 1
fi
cli --command=':reload' >/dev/null
wait_for 90 ready_wf
cli --command="deploy $WAR --name=doctrace-api.war --runtime-name=doctrace-api.war" > "$LOG_DIR/deploy.log" 2>&1
export CI_CA_CERT="$WORK/ca.crt"
wait_for 60 curl -fsS --max-time 5 --cacert "$CI_CA_CERT" https://localhost:8443/api/health
bash "$ROOT/scripts/ci/smoke-tests.sh" | tee "$LOG_DIR/smoke.txt"
python3 "$ROOT/scripts/ci/browser-tests.py" | tee "$LOG_DIR/browser.txt"
# The application itself is never rebuilt or altered by this job.
