#!/bin/bash
# 在模擬器裡開各個畫面並截圖。用法：shots.sh <Kualo.app> <輸出資料夾>
set -uo pipefail
bad=0
APP=$1; OUT=$2; ID=com.dylan.kualo.ios; mkdir -p "$OUT"
D=$(xcrun simctl list devices available -j | python3 -c "
import json,sys
all=[(r,d) for r,l in json.load(sys.stdin)['devices'].items() if 'iOS' in r for d in l if 'Pro Max' in d['name']]
all.sort(key=lambda x:([int(n) for n in x[0].split('iOS-')[1].split('-')],x[1]['name'])); print(all[-1][1]['udid'])")
xcrun simctl boot "$D"; xcrun simctl bootstatus "$D" -b > /dev/null
xcrun simctl status_bar "$D" override --time 9:41 --batteryLevel 100 --batteryState charged
xcrun simctl install "$D" "$APP" || exit 1
xcrun simctl privacy "$D" grant location-always $ID
# 主機忙的時候畫面出來得慢；整片單色的截圖很小，等一下重拍
shot() { sleep "${WAIT:-3}"; for i in 1 2 3 4 5 6 7 8; do xcrun simctl io "$D" screenshot "$OUT/$1.png" > /dev/null 2>&1; [ "$(stat -f %z "$OUT/$1.png")" -gt 220000 ] && break; [ $i = 8 ] && { echo "✗ $1 空白"; bad=1; }; sleep 5; done; l=$(xcrun simctl spawn "$D" launchctl list); [[ $l == *$ID* ]] || { echo "✗ $1 沒有在執行"; bad=1; }; }
open() { xcrun simctl launch --terminate-running-process "$D" $ID "$@" > /dev/null; }
open; WAIT=12 shot idle
open -demo near -color 0; shot near
open -demo over -color 3; shot over
open -demo walk -color 3; shot walk
open -demo wait -color 0; shot wait
xcrun simctl launch "$D" com.apple.Preferences > /dev/null; shot island
for p in voice settings; do open -page $p -color 3; shot $p; done
for l in timing over tones kinds samples manner; do open -page voice -layer $l -color 7; shot v_$l; done
for l in auto island roads upcoming about access; do open -page settings -layer $l -color 4; shot s_$l; done
xcrun simctl spawn "$D" log show --last 6m --predicate 'process == "Kualo" AND messageType >= 16' --style compact 2>/dev/null | tail -60 > "$OUT/log.txt"
cp ~/Library/Logs/DiagnosticReports/Kualo* "$OUT/" 2>/dev/null; ls "$OUT"
# 閃退的原因印在紀錄裡
for f in "$OUT"/Kualo*.ips; do [ -f "$f" ] && python3 -c "
import json,sys
h,b=open(sys.argv[1]).read().split('\n',1); b=json.loads(b); print('閃退',json.dumps(b.get('exception')),json.dumps(b.get('termination')),json.dumps(b.get('asi')))
t=next(t for t in b['threads'] if t.get('triggered')); n=b['usedImages']
for q in t['frames'][:22]: print('  ',n[q['imageIndex']].get('name'),q.get('symbol'),q.get('sourceFile',''),q.get('sourceLine',''))" "$f"; done
exit $bad
