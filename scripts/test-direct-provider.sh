#!/usr/bin/env bash
# A known upstream Retry-After blocks only this dependency-bound test, never counts as PASS.
set -euo pipefail
out="${1:?Evidence output directory required}"
mkdir -p "$out/logs"
if python3 - "$out" <<'PY'
import datetime,json,pathlib,sys
out=pathlib.Path(sys.argv[1]);block=json.loads(pathlib.Path('docs/v3.2/v710/direct-access/DEPENDENCY_BLOCKER.json').read_text())
start=datetime.datetime.fromisoformat('2026-11-29T19:58:21+00:00');until=start+datetime.timedelta(seconds=block['retry_after_seconds_first'])
if datetime.datetime.now(datetime.timezone.utc)<until:
 (out/'DIRECT_PROVIDER_STATUS.json').write_text(json.dumps({'status':'BLOCKED_HTTP429_RETRY_AFTER','tests_executed':0,'retry_not_before':until.isoformat(),'evidence_run':block['run_id'],'pass_claimed':False},indent=2)+'\n')
 print('Descriptor test BLOCKED by verified upstream Retry-After; no dependency request or test PASS.')
 sys.exit(0)
sys.exit(10)
PY
then
  exit 0
else
  guard_status=$?
  if [[ "$guard_status" != "10" ]]; then exit "$guard_status"; fi
fi
timeout --signal=TERM --kill-after=10s 180s mvn -B -f tests/android-provider/pom.xml -Dtest=DirectAssetLeaseTest test 2>&1 | tee "$out/logs/direct-asset-provider-tests.log"
mkdir -p "$out/logs/direct-asset-provider-reports"
cp tests/android-provider/target/surefire-reports/*DirectAssetLeaseTest* "$out/logs/direct-asset-provider-reports/"
python3 - "$out" <<'PY'
import pathlib,json,sys,xml.etree.ElementTree as ET
p=pathlib.Path(sys.argv[1]);s=ET.parse('tests/android-provider/target/surefire-reports/TEST-com.makeuphouse.advisor.DirectAssetLeaseTest.xml').getroot()
assert int(s.get('tests'))==4 and all(int(s.get(k,'0'))==0 for k in ['errors','failures','skipped'])
(p/'DIRECT_PROVIDER_STATUS.json').write_text(json.dumps({'status':'PASS','tests_executed':4,'platform':'Robolectric API35; not device inference'},indent=2)+'\n')
PY
