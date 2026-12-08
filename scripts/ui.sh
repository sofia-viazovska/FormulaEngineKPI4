#!/bin/sh
# Збирає бібліотеку й CRUD-інтерфейс (модуль ui/) і запускає його на http://127.0.0.1:<порт>/.
# Запуск: ./scripts/ui.sh [порт [папка]]   (за замовчуванням 8080 і workbooks/). Для тестів інтерфейсу: ./mvnw -f ui/pom.xml test
cd "$(dirname "$0")/.." || exit 1
./mvnw -B -q -DskipTests install || exit 1
./mvnw -B -q -f ui/pom.xml compile || exit 1
exec java -cp target/classes:ui/target/classes formulaengine.ui.Server "$@"
