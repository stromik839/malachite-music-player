#!/usr/bin/env bash
# Dialogs, sheets and the deeper pages in windows of different sizes: nothing may lie over anything else or reach
# over the edge. The app stands in an activity of the stand's own display here (dialogs open nowhere else).
# Pictures go to sheets-report/. Usage: tools/sheets.sh (as tools/moves.sh)
OUT=sheets-report
. tools/stand_lib.sh

LOOK='{"visualizer":true,"visualizerStyle":"LYRICS","visualizerInstead":"WAVE","visualizerLyricsCome":"AROUND","visualizerLyricsSize":1.35,"lyricsFont":"MONO","blur":true,"coverColorsEverywhere":true,"navPosition":"BOTTOM","navCompact":true}'
order set --es json "$LOOK"; order library; order frames
ONE="Red Band/Red Album/First Song.mp3"

# press NAME PICTURE: a button, and what opens
press() { order press --es name "$1" --ei ms 900 > /dev/null && see "$2" || echo "  (nothing is called «$1»)"; }
close() { order back --ei ms 600 > /dev/null; }

while read -r name w h top bottom; do
  [ -z "$name" ] && continue
  echo "== $name $w x $h"
  id=$(order display --ei w "$(px "$w")" --ei h "$(px "$h")" --ei dpi 220); id=${id##* }
  adb shell am start --display "$id" -n app.malachite.player.stand/app.malachite.player.debug.StandActivity < /dev/null | grep -iE "error|exception"
  order ui --ez activity true --ei w "$(px "$w")" --ei h "$(px "$h")" --ei dpi 220 --ei top "$(px "$top")" --ei bottom "$(px "$bottom")" --ei ms 1200 || continue
  song "First Song" 23500 700
  order go --es screen player --ei ms 700 > /dev/null
  press "Speed and pitch" "$name-speed"; close
  press "Sleep timer" "$name-sleep"; close
  press "Queue" "$name-queue"; close
  press "More" "$name-menu"; press "Lyrics video" "$name-video"; close
  order go --es screen list --ei ms 700 > /dev/null; order go --es screen SONGS --ei ms 500 > /dev/null
  for d in Info EditTags AddToPlaylist Delete HealSelected FindCover; do
    order dialog --es name $d --es song "First Song" --ei ms 900 > /dev/null && see "$name-$d"; close
  done
  order go --es screen ALBUMS --ei ms 600 > /dev/null; press "Blue Album" "$name-album"; close
  order go --es screen ARTISTS --ei ms 600 > /dev/null; press "Grey Band" "$name-artist"; close
  for t in PLAYLISTS HEAL SEARCH STATS ADD; do order go --es screen $t --ei ms 900 > /dev/null; see "$name-$t"; done
  order go --es screen SONGS --ei ms 500 > /dev/null
  for p in Settings SettingsAppearance SettingsMenu Equalizer Help; do order go --es screen $p --ei ms 900 > /dev/null; see "$name-$p"; close; done
  for p in LyricsSync LyricsEdit; do order go --es screen $p --es arg "$ONE" --ei ms 900 > /dev/null; see "$name-$p"; [ $p = LyricsSync ] && { order press --es name "Start (26 lines)" --ei ms 900 > /dev/null && shoot "$name-syncing"; }; close; done
  order go --es screen Recap --ei ms 1200 > /dev/null; see "$name-recap"; close
done << 'SIZES'
his-small 457 392 0 0
phone-side 873 393 24 24
half 393 400 24 0
narrow 240 480 0 0
tiny 220 220 0 0
phone 393 873 24 24
tablet 800 1280 24 24
SIZES
finish
