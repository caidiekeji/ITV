#!/usr/bin/env bash
# Run the host-JVM tests for pure-Java modules (Capability core, OtaRules, StoreCrypto) with JUnit 4
# and measure coverage with JaCoCo. Fails if tests fail or line coverage < MIN_LINE_COVERAGE.
#
#   scripts/run_java_tests.sh [--no-coverage] [--min-line 70]
#
# Tool jars are downloaded from Maven Central into .tooling/ (gitignored) on first use.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ITV="$ROOT/android/packages/apps/ITV"
OUT="$ROOT/out/java-tests"
TOOLING="$ROOT/.tooling"
CLASSES="$OUT/classes"
USE_COVERAGE=1
MIN_LINE=70
while [ $# -gt 0 ]; do
  case "$1" in
    --no-coverage) USE_COVERAGE=0 ;;
    --min-line) MIN_LINE="$2"; shift ;;
    *) echo "unknown arg: $1" >&2; exit 2 ;;
  esac
  shift
done

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVAC="$JAVA_HOME/bin/javac"; JAVA="$JAVA_HOME/bin/java"
elif [ -x "/home/user/toolchain/jdk-17.0.21.1+2/bin/javac" ]; then
  JAVAC="/home/user/toolchain/jdk-17.0.21.1+2/bin/javac"; JAVA="/home/user/toolchain/jdk-17.0.21.1+2/bin/java"
else
  JAVAC="$(command -v javac)"; JAVA="$(command -v java)"
fi
PYTHON="${PYTHON:-python3}"

mkdir -p "$TOOLING" "$CLASSES"
fetch() { # path-rel-to-maven2 dest
  if [ ! -s "$2" ]; then
    echo "downloading $(basename "$2") ..."
    # Maven Central rate-limits shared CI IPs (HTTP 429); retry with backoff, then fall back to
    # Google's official Maven Central mirror (maven-central.storage-download.googleapis.com).
    for base in https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
      if curl -fsSL --retry 4 --retry-all-errors --retry-delay 5 --connect-timeout 20 --max-time 180 \
           -o "$2.part" "$base/$1"; then
        mv "$2.part" "$2"
        return 0
      fi
      rm -f "$2.part"
    done
    echo "failed to download $1 from all mirrors" >&2
    return 1
  fi
}
fetch "junit/junit/4.13.2/junit-4.13.2.jar" "$TOOLING/junit-4.13.2.jar"
fetch "org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar" "$TOOLING/hamcrest-core-1.3.jar"
if [ "$USE_COVERAGE" = "1" ]; then
  fetch "org/jacoco/org.jacoco.agent/0.8.12/org.jacoco.agent-0.8.12-runtime.jar" "$TOOLING/jacocoagent.jar"
  fetch "org/jacoco/org.jacoco.cli/0.8.12/org.jacoco.cli-0.8.12-nodeps.jar" "$TOOLING/jacocli.jar"
fi

rm -rf "$CLASSES" "$OUT/jacoco.exec" "$OUT/report.xml" "$OUT/coverage.md"
mkdir -p "$CLASSES"

SRC_LIST="$OUT/sources.txt"
{
  find "$ITV/Capability/src/org/itv/capability" -maxdepth 1 -name '*.java'
  echo "$ITV/Ota/src/org/itv/ota/OtaRules.java"
  echo "$ITV/Store/src/org/itv/store/StoreCrypto.java"
  echo "$ITV/Store/src/org/itv/store/StorePolicy.java"
  echo "$ITV/ITVUi/src/org/itv/ui/SvgPathParser.java"
  find "$ROOT/tests/java" -name '*.java'
} > "$SRC_LIST"
"$JAVAC" -encoding UTF-8 --release 8 -Xlint:-options -cp "$TOOLING/junit-4.13.2.jar:$TOOLING/hamcrest-core-1.3.jar" -d "$CLASSES" @"$SRC_LIST"

if [ "$USE_COVERAGE" = "1" ]; then
  AGENT="-javaagent:$TOOLING/jacocoagent.jar=destfile=$OUT/jacoco.exec,includes=org.itv.*"
else
  AGENT=""
fi

set +e
"$JAVA" $AGENT -Ditv.root="$ROOT" -cp "$CLASSES:$TOOLING/junit-4.13.2.jar:$TOOLING/hamcrest-core-1.3.jar" \
  org.junit.runner.JUnitCore \
  org.itv.capability.CapabilityCoreTest \
  org.itv.ota.OtaRulesTest \
  org.itv.store.StoreCryptoTest \
  org.itv.ui.SvgPathParserTest \
  org.itv.store.StorePolicyTest \
  org.itv.capability.AppVisibilityTest
TEST_RC=$?
set -e
if [ "$TEST_RC" != "0" ]; then
  echo "java tests FAILED (rc=$TEST_RC)" >&2
  exit "$TEST_RC"
fi
[ "$USE_COVERAGE" = "1" ] || { echo "java tests passed (coverage skipped)"; exit 0; }

"$JAVA" -jar "$TOOLING/jacocli.jar" report "$OUT/jacoco.exec" \
  --classfiles "$CLASSES" \
  --sourcefiles "$ITV/Capability/src,$ITV/Ota/src,$ITV/Store/src" \
  --xml "$OUT/report.xml" --name itv-java >/dev/null

"$PYTHON" - "$OUT/report.xml" "$OUT/coverage.md" "$MIN_LINE" <<'PY'
import sys, xml.etree.ElementTree as ET
report, md, min_line = sys.argv[1], sys.argv[2], float(sys.argv[3])
root = ET.parse(report).getroot()
groups = {"capability core": ["org/itv/capability"]}
groups["ota rules"] = ["org/itv/ota"]
groups["store crypto"] = ["org/itv/store"]

def counters(node):
    out = {}
    for c in node.findall("counter"):
        out[c.get("type")] = (int(c.get("covered")), int(c.get("missed")))
    return out

rows = []
tot_cov = tot_miss = 0
for label, prefixes in groups.items():
    cov = miss = 0
    for pkg in root.findall("package"):
        if pkg.get("name") not in prefixes:
            continue
        for cls in pkg.findall("class"):
            c = counters(cls).get("LINE", (0, 0))
            cov += c[0]; miss += c[1]
    rows.append((label, cov, miss))
    tot_cov += cov; tot_miss += miss
line_pct = 100.0 * tot_cov / (tot_cov + tot_miss) if tot_cov + tot_miss else 0.0
lines = ["# Java host test coverage", "", "| module | lines covered | lines missed | line coverage |", "|---|---|---|---|"]
for label, cov, miss in rows:
    lines.append("| %s | %d | %d | %.1f%% |" % (label, cov, miss, 100.0 * cov / (cov + miss) if cov + miss else 0.0))
lines += ["", "**Total line coverage: %.1f%%** (threshold %.0f%%)" % (line_pct, min_line), ""]
open(md, "w", encoding="utf-8").write("\n".join(lines))
print("\n".join(lines))
if line_pct < min_line:
    sys.stderr.write("coverage %.1f%% is below threshold %.0f%%\n" % (line_pct, min_line))
    sys.exit(1)
PY
echo "java tests passed; coverage report: $OUT/coverage.md"