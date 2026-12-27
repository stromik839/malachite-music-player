#!/usr/bin/env bash
# The app drawn off the screen (the test stand, src/stand) on an emulator: songs change, buttons are pressed, and every
# frame after it is compared with the one before – what changes has to move, not to leap. Pictures go to moves-report/.
# Usage: tools/moves.sh   (the stand's APK built, made-up songs in moves-library/: tools/moves_songs.py)
set -u
OUT=moves-report; mkdir -p "$OUT"; BAD=0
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
    [ -n "$r" ] && { echo "${r#$id }" | cut -c1-300; [[ "$r" == "$id ok"* ]]; return; }
    sleep .3
  done
  echo "no answer"; return 1
}
song() { order song --es song "$1" --ei at "$2" --ei ms "${3:-900}" --ez play "${4:-true}" > /dev/null; }
pictures() { adb exec-out "cd /data/data/app.malachite.player.stand/files/shots 2> /dev/null && tar cf - $1*" 2> /dev/null | tar xf - -C "$OUT" 2> /dev/null; }

# look NAME "what it is" [cells that may leap] -- extras of the order "leaps"
look() {
  local name=$1 what=$2 free=(); shift 2
  while [ "$1" != -- ]; do free+=("$1"); shift; done; shift
  echo "== $what"
  order leaps --es name "$name" --ei keep 3 "$@" | grep -v "^ok"
  pictures "$name"
  python3 tools/leaps.py "$OUT/$name.txt" 8 0.45 ${free[@]+"${free[@]}"} || { BAD=$((BAD + 1)); echo "::error::$what: a leap"; }
  if ls "$OUT/$name"_*.png > /dev/null 2>&1; then
    ffmpeg -loglevel error -y -pattern_type glob -i "$OUT/${name}_*.png" -vf "scale=270:-1,tile=8x3:padding=3:color=gray" -frames:v 1 "$OUT/$name.png"
    mkdir -p "$OUT/frames"; mv "$OUT/$name"_*.png "$OUT/frames/"
  fi
  order run --ei ms 700 > /dev/null
}

LOOK='{"visualizer":true,"visualizerStyle":"LYRICS","visualizerInstead":"WAVE","visualizerLyricsCome":"AROUND","visualizerLyricsSize":1.35,"lyricsFont":"MONO","blur":true,"coverColorsEverywhere":true,"shimmerSeek":"HARMONY","shimmerPlay":"HARMONY","shimmerVisualizer":"HARMONY","shimmerTabs":"HARMONY"}'
order set --es json "$LOOK"; order library; order frames; order ui --ei w 540 --ei h 1200 --ei dpi 220 --ei top 48 --ei bottom 24 --ei ms 2500
song "First Song" 21000 2500; order go --es screen player --ei ms 1500 > /dev/null

# (the thin line of a visualizer beating is not a leap: its place is left out where one is seen)
UNDER=0,.52,1,.70
look fill       "a line fills word by word"                        -- --ei n 150
look words-on   "the next song, both with words and a best moment" -- --es song "Second Song" --ei at 9000 --ei n 48
look words-back "back to the one before"                           -- --es song "First Song" --ei at 41000 --ei n 48
look late       "the player is 4 frames behind the screen"         -- --es song "Second Song" --ei at 0 --ei n 48 --ei lag 4
song "First Song" 41000
look early      "the player is 4 frames ahead of the screen"       -- --es song "Second Song" --ei at 0 --ei n 48 --ei lag -4
song "First Song" 41000
look quick      "three songs one after another, 8 frames apart"    -- --es song "Second Song" --ei at 20000 --es then "Fourth Song|First Song" --ei gap 8 --ei n 60
look quicker    "next and at once back again"                      -- --es song "Second Song" --ei at 20000 --es then "First Song" --ei gap 5 --ei n 50
look to-none    "to a song without words" $UNDER                   -- --es song "Third Song" --ei at 30000 --ei n 50
look from-none  "from it to one with words" $UNDER                 -- --es song "First Song" --ei at 21000 --ei n 50
look to-plain   "to a song without a cover"                        -- --es song "Fifth Song" --ei at 21000 --ei n 50
song "First Song" 21000
look pause      "pause"                                            -- --ez toggle true --ei n 30
look play       "play"                                             -- --ez toggle true --ei n 30
look shuffle    "shuffle on"                                       -- --ez shuffle true --ei n 30
look repeat     "repeat on"                                        -- --ez repeat true --ei n 30
look repeat-one "repeat one"                                       -- --ez repeat true --ei n 30
look heart      "the heart taken away"                             -- --ez fav true --ei n 45
look heart-on   "the heart given"                                  -- --ez fav true --ei n 45
# the lyrics on the whole screen (the button under the seek bar)
look open       "the words open"                                   -- --ei x 200 --ei y 1132 --ei n 45
look big        "another song under open words"                    -- --es song "Second Song" --ei at 20000 --ei n 50
look big-quick  "two more, quickly"                                -- --es song "Fourth Song" --ei at 20000 --es then "First Song" --ei gap 7 --ei n 55
look close      "the words close"                                  -- --ei x 200 --ei y 1132 --ei n 45
# without colours that flow, and the other looks
order set --es json '{"shimmerSeek":"OFF","shimmerPlay":"OFF","shimmerVisualizer":"OFF"}' > /dev/null; order run --ei ms 900 > /dev/null
look still      "the next song, colours that stand still"          -- --es song "Second Song" --ei at 9000 --ei n 48
for s in WAVE MOUNTAINS CIRCLE; do
  order set --es json "{\"visualizerStyle\":\"$s\"}" > /dev/null; order run --ei ms 900 > /dev/null
  look "look-$s" "a song changes under the look $s" $UNDER -- --es song "First Song" --ei at 21000 --ei n 45
  song "Second Song" 9000
done
order set --es json '{"visualizerStyle":"RING"}' > /dev/null; order run --ei ms 900 > /dev/null
look look-RING  "a song changes under the look RING" 0,.1,1,.62    -- --es song "First Song" --ei at 21000 --ei n 45
order set --es json "$LOOK" > /dev/null
# the list with the small player (the pill of the tabs at the right runs past quickly)
order go --es screen list --ei ms 900 > /dev/null; order go --es screen SONGS --ei ms 900 > /dev/null
look list       "a song changes in the list"                       -- --es song "Second Song" --ei at 9000 --ei n 45
look list-quick "two more, quickly"                                -- --es song "Fourth Song" --ei at 20000 --es then "First Song" --ei gap 7 --ei n 55
look tab        "another tab" .78,0,1,1                            -- --es screen ARTISTS --ei n 40
look tab-back   "and back" .78,0,1,1                               -- --es screen SONGS --ei n 40

# what the pages of settings show in different modes (to be looked at)
page() {
  order set --es json "$2" > /dev/null; order go --es screen "$3" --ei ms 900 > /dev/null
  order shot --es name "$1" > /dev/null; pictures "$1"; order go --es screen back --ei ms 500 > /dev/null
}
order ui --ei w 540 --ei h 4200 --ei dpi 220 --ei top 48 --ei bottom 24 --ei ms 1500 > /dev/null
for s in LYRICS MOUNTAINS RING SCOPE; do page "page-sound-$s" "{\"visualizerStyle\":\"$s\"}" SettingsPlayback; done
page page-look-covers '{"visualizerStyle":"LYRICS","coverColorsEverywhere":true}' SettingsAppearance
page page-look-own '{"coverColorsEverywhere":false}' SettingsAppearance
page page-tabs '{"navPosition":"LEFT","tabs":["SONGS","ARTISTS"]}' SettingsMenu
page page-widget '{"navPosition":"BOTTOM"}' SettingsWidgets
page page-lyrics '{}' SettingsLyrics
page page-advanced '{}' SettingsAdvanced

adb logcat -d -v threadtime > "$OUT/logcat.txt"
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: app.malachite.player.stand"; then
  echo "::error::the stand crashed"; grep -A30 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -60; BAD=$((BAD + 1))
fi
echo "leaps in $BAD places"
[ "$BAD" = 0 ]
