#!/usr/bin/env bash
# How long a change of songs keeps the main thread, frame by frame, and what with: to be compared with the same of
# another version (an emulator is not a phone, but it is the same emulator). The numbers are in the log and in
# pace-report/. Usage: tools/pace.sh (as tools/moves.sh)
OUT=pace-report
. tools/stand_lib.sh

LOOK='{"visualizer":true,"visualizerStyle":"LYRICS","visualizerInstead":"WAVE","visualizerLyricsCome":"AROUND","visualizerLyricsSize":1.35,"lyricsFont":"MONO","blur":true,"coverColorsEverywhere":true,"shimmerSeek":"HARMONY","shimmerPlay":"HARMONY","shimmerVisualizer":"HARMONY","shimmerTabs":"HARMONY"}'
adb shell cmd package compile -m speed -f app.malachite.player.stand
order set --es json "$LOOK"; order library; order ui --ei w 1080 --ei h 2400 --ei dpi 440 --ei top 96 --ei bottom 48 --ei ms 2500
SONGS=("Second Song" "Fourth Song" "First Song" "Third Song" "Fifth Song")
song "First Song" 21000 2500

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
import re, sys, collections
all_, long_ = collections.defaultdict(list), collections.defaultdict(list)
for l in open(sys.argv[1]):
    m = re.match(r"(\w+) .*?всего (\d+) мс, коротких (\d+), долгие[^:]*:[^:]*:(.*)", l) or re.match(r"(\w+) .*?всего (\d+) мс, коротких (\d+)()", l)
    if not m:
        continue
    all_[m.group(1)].append(int(m.group(2)))
    long_[m.group(1)].append(sorted((int(a) + int(b) for a, b in re.findall(r"\d+:(\d+)\([\d+]*\)\+(\d+)", l)), reverse=True))
for k in all_:
    n = len(all_[k])
    print(f"== {k}: {n} changes; all 60 frames {sum(all_[k]) / n:.0f} ms, the longest frame {sum((x or [9])[0] for x in long_[k]) / n:.0f} ms, "
          f"the three longest {sum(sum(x[:3]) for x in long_[k]) / n:.0f} ms, frames over 16 ms {sum(sum(v > 16 for v in x) for x in long_[k]) / n:.1f}, over 32 ms {sum(sum(v > 32 for v in x) for x in long_[k]) / n:.1f}")
PY
order go --es screen player --ei ms 1500 > /dev/null
for q in "Second Song" "First Song" "Second Song"; do
  order ahead --es song "$q" --ei ms 700 > /dev/null
  order why --es song "$q" --ei at 20000 --ei n 40 --ei top 60 | tr ';' '\n' | cut -c1-140 >> "$OUT/why.txt"; echo >> "$OUT/why.txt"
  order run --ei ms 1500 > /dev/null
done
head -64 "$OUT/why.txt"
finish; exit 0
