#!/bin/sh
# Teste rápido sem Android: regras da busca e cores iguais no XML e no Java.
set -e
cd "$(dirname "$0")/.."
out=$(mktemp -d)
javac -d "$out" app/src/main/java/com/ascplay/app/SearchMatch.java tests/SearchMatchTest.java
java -cp "$out" com.ascplay.app.SearchMatchTest
for pair in BG:bg SURFACE:surface SURFACE_HIGH:surface_high BORDER:border ACCENT:accent ACCENT_LIGHT:accent_light LIVE:live SERIES:series TEXT:text TEXT2:text2 MUTED:muted ERROR:error OK:ok; do
  java=$(sed -n "s/.* int ${pair%:*} = 0xFF\([0-9A-F]*\);.*/\1/p" app/src/main/java/com/ascplay/app/Ui.java)
  xml=$(sed -n "s/.*name=\"asc_${pair#*:}\">#\([0-9A-F]*\)<.*/\1/p" app/src/main/res/values/asc_colors.xml)
  [ -n "$java" ] && [ "$java" = "$xml" ] || { echo "cor diferente: $pair"; exit 1; }
done
echo "cores: ok"

# Lista guardada no aparelho (usa imitações do Android e do servidor em tests/cache/stubs)
out=$(mktemp -d)
javac -d "$out" -encoding UTF-8 tests/cache/stubs/android/content/Context.java \
  tests/cache/stubs/com/ascplay/app/*.java tests/cache/CacheTest.java \
  app/src/main/java/com/ascplay/app/{SearchIndex,SearchMatch,M3uApi,M3uDisk,Loading}.java
java -cp "$out" com.ascplay.app.CacheTest
