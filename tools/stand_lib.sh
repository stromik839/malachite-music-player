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
    [ -n "$r" ] && { echo "${r#$id }" | cut -c1-3000; [[ "$r" == "$id ok"* ]]; return; }
    sleep .3
  done
  echo "no answer"; return 1
}
song() { order song --es song "$1" --ei at "$2" --ei ms "${3:-900}" --ez play "${4:-true}" > /dev/null; }
pictures() { adb exec-out "cd /data/data/app.malachite.player.stand/files/shots 2> /dev/null && tar cf - $1*" < /dev/null 2> /dev/null | tar xf - -C "$OUT" 2> /dev/null; }
# see NAME: what is wrong on the screen now (things over one another or over the edge), and a picture of it
see() {
  local r; r=$(order crowd)
  [[ "$r" == ok\ чисто* ]] && echo "  $1: ${r#ok }" || { echo "::error::$1: ${r#ok }"; BAD=$((BAD + 1)); }
  shoot "$1"
}
shoot() { order shot --es name "$1" > /dev/null; pictures "$1"; }
# dp in the pixels of the stand's display (220 dots an inch)
px() { echo $(( $1 * 11 / 8 )); }
# the last thing of every check: did the app fall, and how much was found
finish() {
  adb logcat -d -v threadtime > "$OUT/logcat.txt"
  if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: app.malachite.player.stand"; then
    echo "::error::the stand crashed"; grep -A30 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -60; BAD=$((BAD + 1))
  fi
  echo "trouble in $BAD places"
  [ "$BAD" = 0 ]
}
