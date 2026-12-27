#!/usr/bin/env bash
# What the checks with the test stand (src/stand) have in common: it is put on the emulator with the made-up songs,
# gets orders and hands over its pictures. Meant to be read by them: . tools/stand_lib.sh
set -u
mkdir -p "$OUT"; BAD=0
adb root > /dev/null; sleep 3; adb wait-for-device
adb install -r -g app/build/outputs/apk/stand/app-stand.apk || exit 1
adb shell appops set app.malachite.player.stand MANAGE_EXTERNAL_STORAGE allow
adb push moves-library /data/local/tmp/ > /dev/null
# the emulator is new every time: the folder of the songs is not there yet
adb shell 'F=/data/data/app.malachite.player.stand/files; mkdir -p $F && cp -r /data/local/tmp/moves-library $F/lib && chown -R $(stat -c %u:%g /data/data/app.malachite.player.stand) $F && restorecon -R $F'
adb logcat -c

# an order to the stand; prints its answer
order() {
  local id=$RANDOM$RANDOM q="" a r
  for a in "$@"; do q+=" '${a//\'/}'"; done
  adb shell "am start-foreground-service -n app.malachite.player.stand/app.malachite.player.debug.StandService --es id $id --es do $q" < /dev/null | grep -iE "error|exception"
  for _ in $(seq 400); do
    r=$(adb shell "grep -a ^$id /data/data/app.malachite.player.stand/files/stand.log 2> /dev/null" < /dev/null | tr -d '\r')
    [ -n "$r" ] && { echo "${r#$id }" | cut -c1-1500; [[ "$r" == "$id ok"* ]]; return; }
    sleep .3
  done
  echo "no answer"; return 1
}
song() { order song --es song "$1" --ei at "$2" --ei ms "${3:-900}" --ez play "${4:-true}" > /dev/null; }
pictures() { adb exec-out "cd /data/data/app.malachite.player.stand/files/shots 2> /dev/null && tar cf - $1*" < /dev/null 2> /dev/null | tar xf - -C "$OUT" 2> /dev/null; }
