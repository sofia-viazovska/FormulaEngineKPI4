#!/bin/sh
# Вимірює інкрементальний перерахунок проти повного. Результат — таблиця Markdown у консолі.
# Запуск: ./scripts/benchmark.sh [кількість клітинок, за замовчуванням 10000] [файл.csv]
cd "$(dirname "$0")/.." || exit 1
# без встановленого Maven беремо обгортку з проєкту
if command -v mvn >/dev/null 2>&1; then MVN=mvn; else MVN=./mvnw; fi
$MVN -B -q test-compile || exit 1
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp target/classes:target/test-classes formulaengine.bench.RecalculationBenchmark "$@"
