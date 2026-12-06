#!/usr/bin/env bash
set -Eeuo pipefail
[[ $# == 3 && -f $1 && -f $2/index.html ]]
: "${GITHUB_SHA:?}" "${GITHUB_RUN_ID:?}" "${GITHUB_RUN_ATTEMPT:?}" "${WILDFLY_VERSION:?}"
mkdir -p "$3"
cp "$1" "$3/doctrace-api.war"
tar -C "$2" -czf "$3/frontend.tar.gz" .
(
  cd "$3"
  sha256sum doctrace-api.war frontend.tar.gz > SHA256SUMS
  python3 - <<'PY'
import json,os,pathlib
hashes={name:digest for digest,name in (line.split() for line in pathlib.Path('SHA256SUMS').read_text().splitlines())}
pathlib.Path('release.json').write_text(json.dumps({'commit':os.environ['GITHUB_SHA'],'run_id':os.environ['GITHUB_RUN_ID'],'run_attempt':os.environ['GITHUB_RUN_ATTEMPT'],'wildfly':os.environ['WILDFLY_VERSION'],'application_version':'0.1.0-SNAPSHOT','sha256':hashes},indent=2)+'\n')
PY
  sha256sum -c SHA256SUMS
)
