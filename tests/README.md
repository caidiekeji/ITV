# Tests

- `python3 -m unittest discover -s tests -p 'test_*.py' -v` — host tools (probe/route/repack/ota/store/
  sizegate/purity/lint/packaging/compat/diag/flash/bringup) against synthetic fixtures.
- Java host tests (`tests/java/`) compile the pure-Java parts (Capability core, OtaRules, Store catalog
  rules, LegacyCommon pieces) with `javac` and run them on the host JVM; `scripts/run_java_tests.sh`
  drives them and reports line/branch coverage from JaCoCo if `JACOCO_HOME` is set, otherwise prints
  the plain test summary (coverage numbers are only reported when Jacoco actually ran).

Fixtures are **synthetic** (small ext4 images, fake dumps). No test claims to have run on a real
device or against a real vendor firmware.
