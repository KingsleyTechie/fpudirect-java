#!/usr/bin/env bash
# Reproduces every Java table and figure input of the paper
#   "Direct Access to the Floating Point Unit from Java" (Ndeekor and Ugwumba, 2026).
# Frozen artifact: Java 21 with the FFM API as a preview feature, exactly as measured.
# Requires: JDK 21 (javac/java on PATH), gcc, Linux x86-64. Run from this directory.
set -euo pipefail
cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
gcc -O2 -fPIC -shared -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -o native/libfpujni.so native/fpujni.c

rm -rf out && mkdir -p out results
javac --release 21 --enable-preview --add-modules jdk.incubator.vector -d out src/*.java

J=(java --enable-preview --add-modules jdk.incubator.vector --enable-native-access=ALL-UNNAMED -cp out)
"${J[@]}" ExperimentsJava

{
  echo "mode|operations|checked|enclosed|degenerate_intervals|first_failure_index|runtime_ms"
  for ops in java native; do
    "${J[@]}" -Xint                    IntervalJitCheck "interpreter only (-Xint)" "$ops" | grep '|'
    "${J[@]}" -XX:TieredStopAtLevel=1  IntervalJitCheck "C1 compiler only" "$ops"         | grep '|'
    "${J[@]}"                          IntervalJitCheck "default tiered C1 and C2" "$ops" | grep '|'
  done
} > results/java_j3_jit_interval.csv

"${J[@]}" FlagMonitor > results/java_flag_monitor.csv
echo "results written to $(pwd)/results"
