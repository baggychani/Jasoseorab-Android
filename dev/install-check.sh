#!/bin/bash
# 켜져 있는 가상 핸드폰에서, 지난 버전 위에 새 버전을 설치해도 앱이 켜지고 글이 남는지 본다. 글은 지어낸 것이다.
#   dev/install-check.sh <지난 버전.apk> <새 버전.apk>     adb root가 되는 가상 핸드폰(google_apis가 아닌 default)에서만 된다.
set -euo pipefail
old=$1 new=$2 app=io.github.baggychani.jasoseorab
here=$(cd "$(dirname "$0")" && pwd) tmp=$(mktemp -d)
data=/data/data/$app/files/data

fail() { echo "::error::$1"; adb logcat -d -b crash | tail -40; exit 1; }
start() {
  adb shell am start -W -n "$app/.MainActivity" >/dev/null
  sleep "${WAIT:-10}"
  adb shell pidof "$app" >/dev/null || fail "앱이 켜지지 않아요: $1"
}
# 처음 열면 나오는 종이는 뒤로 가기로 닫고, 서랍장 위의 마감 쪽지에 지원서 이름이 보이는지 본다.
sees() {
  for _ in 1 2 3 4 5; do
    adb shell uiautomator dump /sdcard/screen.xml >/dev/null 2>&1 || true
    adb exec-out cat /sdcard/screen.xml 2>/dev/null | grep -q '지어낸빵집' && return
    adb shell input keyevent 4; sleep 3
    adb shell am start -n "$app/.MainActivity" >/dev/null; sleep 3
  done
  fail "글이 보이지 않아요: $1"
}

adb root >/dev/null; sleep 3; adb wait-for-device
adb uninstall "$app" >/dev/null 2>&1 || true
adb install "$old" >/dev/null; start "지난 버전"; adb shell am force-stop "$app"
node -e 'const p = require(process.argv[1]); Object.assign(p, { name: "지어낸빵집", deadline: "2099-12-31" }); require("fs").writeFileSync(process.argv[2], JSON.stringify(p, null, 2)); console.log(p.id)' "$here/../core/src/test/resources/pc/project.json" "$tmp/project.json" > "$tmp/id"
file=$data/projects/$(cat "$tmp/id").json
owner=$(adb shell stat -c %u "/data/data/$app/files" | tr -d '\r')
adb push "$tmp/project.json" /data/local/tmp/project.json >/dev/null
adb shell "mkdir -p $data/projects && cp /data/local/tmp/project.json $file && chown -R $owner:$owner $data && restorecon -R $data"
start "지난 버전에서 글 열기"; sees "지난 버전"

adb logcat -b crash -c
adb install -r "$new" >/dev/null; start "새 버전"; sees "새 버전"
adb exec-out cat "$file" > "$tmp/after.json"
cmp "$tmp/project.json" "$tmp/after.json" || fail "설치한 뒤에 글이 달라졌어요."
[ -z "$(adb logcat -d -b crash | grep "$app" || true)" ] || fail "앱이 도중에 멈췄어요."
adb shell dumpsys package "$app" | grep -m1 versionName
echo "지난 버전 위에 설치해도 앱이 켜지고 글이 그대로예요."
