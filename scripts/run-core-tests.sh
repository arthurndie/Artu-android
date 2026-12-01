#!/usr/bin/env bash
# Compile and run the :core tests with a plain Kotlin compiler (no Gradle, no internet needed beyond kotlinc itself).
# Usage: KOTLINC=/path/to/kotlinc/bin/kotlinc scripts/run-core-tests.sh
# With Gradle you would simply run: ./gradlew :core:test
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
KOTLINC="${KOTLINC:-kotlinc}"
OUT="${OUT:-$(mktemp -d)}"
MAIN=$(find "$ROOT/core/src/main/kotlin" -name '*.kt')
TESTS=$(find "$ROOT/core/src/test/kotlin" -name '*.kt' ! -name 'CoreTest.kt')
"$KOTLINC" -jvm-target 17 -nowarn -d "$OUT/main.jar" $MAIN
"$KOTLINC" -jvm-target 17 -nowarn -cp "$OUT/main.jar" -d "$OUT/tests.jar" $TESTS "$ROOT/core/src/localRunner/kotlin/LocalRunner.kt"
KOTLIN_HOME="$(cd "$(dirname "$(readlink -f "$(command -v "$KOTLINC")")")/.." && pwd)"
java -cp "$OUT/main.jar:$OUT/tests.jar:$KOTLIN_HOME/lib/kotlin-stdlib.jar" LocalRunnerKt
