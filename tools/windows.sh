#!/usr/bin/env bash
# The app in windows of every size (the test stand, src/stand): phones upright and on their side, halves of a split
# screen, small floating windows, a foldable, a tablet. Nothing may lie over anything else or reach over the edge.
# Pictures go to windows-report/. Usage: tools/windows.sh (as tools/moves.sh)
OUT=windows-report
. tools/stand_lib.sh

LOOK='{"visualizer":true,"visualizerStyle":"LYRICS","visualizerInstead":"WAVE","visualizerLyricsCome":"AROUND","visualizerLyricsSize":1.35,"lyricsFont":"MONO","blur":true,"coverColorsEverywhere":true,"navPosition":"BOTTOM","navCompact":true}'
order set --es json "$LOOK"; order library; order frames

# see NAME: what is wrong on the screen now, and a picture of it
see() {
  local r; r=$(order crowd)
  [[ "$r" == ok\ чисто* ]] && echo "  $1: ${r#ok }" || { echo "::error::$1: ${r#ok }"; BAD=$((BAD + 1)); }
  order shot --es name "$1" > /dev/null; pictures "$1"
}

# a name, its width and height (dp), the bars of the system at the top and the bottom (dp)
while read -r name w h top bottom; do
  [ -z "$name" ] && continue
  echo "== $name $w x $h"
  px() { echo $(( $1 * 11 / 8 )); }
  order ui --ei w "$(px "$w")" --ei h "$(px "$h")" --ei dpi 220 --ei top "$(px "$top")" --ei bottom "$(px "$bottom")" --ei ms 1200 > /dev/null
  song "First Song" 23500 700
  order go --es screen player --ei ms 700 > /dev/null; see "$name-song"
  song "Second Song" 23500 900; see "$name-long"
  order press --es name Lyrics --ei ms 900 > /dev/null && see "$name-words" || echo "  (no button for the words)"
  song "Third Song" 23500 900; see "$name-wave"
  order go --es screen list --ei ms 700 > /dev/null; order go --es screen SONGS --ei ms 700 > /dev/null; see "$name-songs"
  order go --es screen ALBUMS --ei ms 700 > /dev/null; see "$name-albums"
  order go --es screen SettingsPlayback --ei ms 900 > /dev/null; see "$name-settings"
  order go --es screen back --ei ms 500 > /dev/null
done << 'SIZES'
phone 393 873 24 24
phone-side 873 393 24 24
half 393 400 24 0
his-small 457 392 0 0
his-2to1 804 395 0 0
three-four 393 523 0 0
phone-small 360 640 24 24
phone-smaller 320 569 24 24
small-side 569 320 24 0
fold 673 841 24 24
fold-side 841 673 24 24
tablet 800 1280 24 24
tablet-side 1280 800 24 24
square 300 300 0 0
narrow 240 480 0 0
tiny 220 220 0 0
strip 400 150 0 0
big-square 600 560 0 0
SIZES

adb logcat -d -v threadtime > "$OUT/logcat.txt"
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: app.malachite.player.stand"; then
  echo "::error::the stand crashed"; grep -A30 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -60; BAD=$((BAD + 1))
fi
echo "trouble in $BAD places"
[ "$BAD" = 0 ]
