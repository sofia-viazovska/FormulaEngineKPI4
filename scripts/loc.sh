#!/bin/sh
# Рахує рядки алгоритмічного ядра (src/main/java): без порожніх і суто коментарних.
# Вимога курсу: >= 3000. Запуск: ./scripts/loc.sh
cd "$(dirname "$0")/.." || exit 1
find src/main/java -name '*.java' -print0 \
  | xargs -0 cat \
  | grep -v -E '^[[:space:]]*($|//|/\*|\*|\*/)' \
  | wc -l | awk '{print "core LOC:", $1}'
