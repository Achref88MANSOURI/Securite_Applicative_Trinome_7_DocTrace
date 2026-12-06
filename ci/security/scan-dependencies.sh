#!/usr/bin/env bash
set -Eeuo pipefail
ROOT=$(pwd)
mkdir -p scan-input/frontend security-reports/backend security-reports/frontend
[[ -s scan-input/backend/doctrace-api-0.1.0-SNAPSHOT.war ]] || { echo 'Backend WAR missing or empty' >&2; exit 1; }
cp frontend/package-lock.json frontend/package.json scan-input/frontend/
# Scanning the WAR covers packaged Java libraries, not WildFly-provided modules.
# The npm lock covers build-time and runtime dependencies (including dev dependencies).
# Pin image digest before adoption as a production trust requirement; version is explicit here.
IMAGE=aquasec/trivy:0.76.0
trivy() {
  docker run --rm -v "$ROOT/scan-input:/scan:ro" -v "$ROOT/security-reports:/reports" \
    -v doctrace-trivy-cache:/root/.cache/trivy "$IMAGE" "$@"
}
# In Trivy 0.76, fs disables individual package analyzers, including JAR/WAR.
# rootfs enables archive analysis but disables lockfiles: scan the two targets separately.
echo 'Scanning Java libraries packaged inside the backend WAR (rootfs/library)'
trivy rootfs --pkg-types library --scanners vuln --format cyclonedx --output /reports/backend/sbom.cdx.json /scan/backend
trivy rootfs --pkg-types library --scanners vuln --list-all-pkgs --format json --output /reports/backend/vulnerabilities.json /scan/backend
echo 'Scanning npm lockfile, including development dependencies (fs)'
trivy fs --scanners vuln --include-dev-deps --format cyclonedx --output /reports/frontend/sbom.cdx.json /scan/frontend
trivy fs --scanners vuln --include-dev-deps --list-all-pkgs --format json --output /reports/frontend/vulnerabilities.json /scan/frontend
# A successful command without detected packages must not masquerade as coverage.
python3 - <<'PY'
import json,pathlib
for scope,kind in (('backend','jar'),('frontend','npm')):
    report=json.loads(pathlib.Path(f'security-reports/{scope}/vulnerabilities.json').read_text())
    packages=[p for r in report.get('Results',[]) if r.get('Type')==kind for p in r.get('Packages',[])]
    if not packages: raise SystemExit(f'SCA coverage missing: {scope} ({kind})')
    print(f'SCA coverage: {scope} ({kind}), {len(packages)} packages')
    if scope=='backend':
        for p in packages: print(f'  Java: {p["Name"]}@{p["Version"]}')
PY
# Do not ignore unfixed vulnerabilities: high or critical findings block the release.
# Run both gates even when one fails, preserving a failing final status.
status=0
trivy rootfs --pkg-types library --scanners vuln --severity HIGH,CRITICAL --exit-code 1 /scan/backend || status=1
trivy fs --scanners vuln --include-dev-deps --severity HIGH,CRITICAL --exit-code 1 /scan/frontend || status=1
exit "$status"
