#!/usr/bin/env bash
set -Eeuo pipefail
ROOT=$(pwd)
mkdir -p scan-input/frontend security-reports
cp frontend/package-lock.json frontend/package.json scan-input/frontend/
# Scanning the WAR covers packaged Java libraries, not WildFly-provided modules.
# The npm lock covers build-time and runtime dependencies (including dev dependencies).
# Pin image digest before adoption as a production trust requirement; version is explicit here.
IMAGE=aquasec/trivy:0.76.0
trivy() {
  docker run --rm -v "$ROOT/scan-input:/scan:ro" -v "$ROOT/security-reports:/reports" \
    -v doctrace-trivy-cache:/root/.cache/trivy "$IMAGE" "$@"
}
trivy fs --scanners vuln --include-dev-deps --format cyclonedx --output /reports/sbom.cdx.json /scan
trivy fs --scanners vuln --include-dev-deps --format json --output /reports/vulnerabilities.json /scan
# Do not ignore unfixed vulnerabilities: high or critical findings block the release.
trivy fs --scanners vuln --include-dev-deps --severity HIGH,CRITICAL --exit-code 1 /scan
