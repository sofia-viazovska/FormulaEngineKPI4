#!/bin/sh
# Вимірює інкрементальний перерахунок проти повного. Результат — таблиця Markdown у консолі.
# Запуск: ./scripts/benchmark.sh [кількість клітинок, за замовчуванням 10000]
cd "$(dirname "$0")/.." || exit 1
mvn -B -q test-compile || exit 1
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp target/classes:target/test-classes formulaengine.bench.RecalculationBenchmark "$@"
