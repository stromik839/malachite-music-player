#!/usr/bin/env bash
# How long a change of songs keeps the main thread, frame by frame, and what with: to be compared with the same of
# another version (an emulator is not a phone, but it is the same emulator). The numbers are in the log and in
# pace-report/. Usage: tools/pace.sh (as tools/moves.sh)
OUT=pace-report
. tools/stand_lib.sh

LOOK='{"visualizer":true,"visualizerStyle":"LYRICS","visualizerInstead":"WAVE","visualizerLyricsCome":"AROUND","visualizerLyricsSize":1.35,"lyricsFont":"MONO","blur":true,"coverColorsEverywhere":true,"shimmerSeek":"HARMONY","shimmerPlay":"HARMONY","shimmerVisualizer":"HARMONY","shimmerTabs":"HARMONY"}'
adb shell cmd package compile -m speed -f app.malachite.player.stand
order set --es json "$LOOK"; order library; order ui --ei w 540 --ei h 1200 --ei dpi 220 --ei top 48 --ei bottom 24 --ei ms 2500
SONGS=("Second Song" "Fourth Song" "First Song" "Third Song" "Fifth Song")
song "First Song" 21000 2500
# how fast this machine is: the build servers differ by half as much again and more, numbers of two runs are compared by this one
echo "== this machine counts to a million in $(adb shell 'S=$(date +%s%N); i=0; while [ $i -lt 1000000 ]; do i=$((i+1)); done; echo $(( ($(date +%s%N) - S) / 1000000 ))' < /dev/null | tr -d '\r') ms"

# rounds NAME: every song after the one before, five times over; the first round warms up
rounds() {
  for round in 0 1 2 3 4; do
    for q in "${SONGS[@]}"; do
      order ahead --es song "$q" --ei ms 700 > /dev/null
      r=$(order change --es song "$q" --ei at 20000 --ei n 60 --ez real true)
      [ $round = 0 ] || echo "$1 $q: ${r#ok }" | tee -a "$OUT/pace.txt" | cut -c1-300
      order run --ei ms 2600 > /dev/null
    done
  done
}
order go --es screen player --ei ms 1500 > /dev/null; rounds player
order go --es screen list --ei ms 900 > /dev/null; order go --es screen SONGS --ei ms 1200 > /dev/null; rounds list
python3 - "$OUT/pace.txt" << 'PY'
# the main thread's own time (tenths of a millisecond) in each of the 60 frames: composing, effects and layout + drawing
import re, sys, collections
all_ = collections.defaultdict(list)
for l in open(sys.argv[1]):
    m = re.match(r"(\w+) .*?рисование\):([ \d+]*);", l)
    if m:
        all_[m.group(1)].append([sum(map(int, f.split("+"))) / 10 for f in m.group(2).split()])
for k, v in all_.items():
    n = len(v)
    mean = lambda f: sum(map(f, v)) / n
    print(f"== {k}: {n} changes; 60 frames {mean(sum):.0f} ms, the longest {mean(max):.0f}, the three longest {mean(lambda x: sum(sorted(x)[-3:])):.0f}, "
          f"over 8 ms {mean(lambda x: sum(y > 8 for y in x)):.1f} frames, over 16 ms {mean(lambda x: sum(y > 16 for y in x)):.1f}")
    print("==   one by one: " + " ".join(f"{sum(x[i] for x in v if len(x) > i) / n:.0f}" for i in range(24)))
PY
finish; exit 0
