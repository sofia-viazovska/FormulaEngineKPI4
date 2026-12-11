#!/usr/bin/env python3
"""Збирає змінні числа проєкту зі звітів і пише їх в одне місце: docs/metrics.md.

Джерела: target/surefire-reports (тести), target/site/jacoco/jacoco.csv (покриття), target/pit-reports/mutations.xml
(мутаційні тести), src/main/java (рядки коду). Таблицю рядків за пакетами в README скрипт переписує сам, решта README на числа
лише посилається. Запуск після змін у коді:

    ./mvnw -B verify && python3 scripts/update-metrics.py

PIT триває ~20 хвилин, тож його блок береться з наявного mutations.xml і позначається УСТАРІЛО, якщо код змінився пізніше за звіт.
"""
import collections
import csv
import datetime
import glob
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def loc(path):
    """Рядки коду як у scripts/loc.sh: без порожніх і суто коментарних."""
    total = 0
    for dirpath, _, files in os.walk(path):
        for name in files:
            if name.endswith(".java"):
                with open(os.path.join(dirpath, name), encoding="utf-8") as f:
                    for line in f:
                        s = line.strip()
                        if s and not s.startswith(("//", "/*", "*")):
                            total += 1
    return total


def newest_source():
    """Зміна виробничого коду робить звіт PIT застарілим; новий тест не міняє, які мутанти вижили (лише може вбити більше)."""
    newest = 0.0
    for base in ("src/main/java",):
        for dirpath, _, files in os.walk(os.path.join(ROOT, base)):
            for name in files:
                newest = max(newest, os.path.getmtime(os.path.join(dirpath, name)))
    return newest


def tests():
    total = failures = skipped = 0
    for report in glob.glob(os.path.join(ROOT, "target/surefire-reports/TEST-*.xml")):
        suite = ET.parse(report).getroot()
        total += len(list(suite.iter("testcase")))  # атрибут tests не рахує динамічні тести, як це робить Maven
        failures += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
        skipped += int(suite.get("skipped", 0))
    return total, failures, skipped


def coverage():
    path = os.path.join(ROOT, "target/site/jacoco/jacoco.csv")
    if not os.path.exists(path):
        return None
    rows = list(csv.DictReader(open(path, encoding="utf-8")))
    total = lambda column: sum(int(r[column]) for r in rows)
    return (total("BRANCH_COVERED"), total("BRANCH_MISSED"), total("LINE_COVERED"), total("LINE_MISSED"))


def pit():
    path = os.path.join(ROOT, "target/pit-reports/mutations.xml")
    if not os.path.exists(path):
        return None
    counts = collections.Counter()
    survivors = []
    for m in ET.parse(path).getroot().iter("mutation"):
        counts[m.get("status")] += 1
        if m.get("status") in ("SURVIVED", "NO_COVERAGE"):
            survivors.append((m.findtext("sourceFile", "").removesuffix(".java"), int(m.findtext("lineNumber", "0"))))
    return counts, os.path.getmtime(path), survivors


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True).stdout.strip()


def percent(part, whole):
    return f"{100 * part / whole:.2f}".replace(".", ",") if whole else "—"


def documented(doc):
    """Пари (клас, рядок), згадані в документі: «Клас:123», «Клас:123, 124», «`Клас:1`, `2`», «`Клас` 12, 34»."""
    found = set()
    for cls, rest in re.findall(r"`?([A-Z][A-Za-z$]*)[:` ]\s*((?:\d+(?:`?\s*[,і–-]\s*`?\d+)*))", doc):
        for number in re.findall(r"\d+", rest):
            found.add((cls, int(number)))
    return found


def survivors_block(counts, survivors, mtime, doc, stale):
    total = sum(counts.values())
    detected = counts["KILLED"] + counts["TIMED_OUT"] + counts["MEMORY_ERROR"]
    when = datetime.datetime.fromtimestamp(mtime).strftime("%Y-%m-%d %H:%M")
    lines = [f"Звіт PIT від {when}" + (" (**УСТАРІЛО**: виробничий код змінено пізніше)" if stale else "") + ".",
             "",
             f"Мутантів {total}: KILLED {counts['KILLED']}, TIMED_OUT {counts['TIMED_OUT']}, MEMORY_ERROR {counts['MEMORY_ERROR']} "
             f"(виявлено {detected}, {percent(detected, total)} %), **SURVIVED {counts['SURVIVED']}**, NO_COVERAGE {counts['NO_COVERAGE']}, "
             f"RUN_ERROR {counts['RUN_ERROR']}."]
    known = documented(re.sub(r"<!-- metrics:begin -->.*?<!-- metrics:end -->", "", doc, flags=re.S))  # сам блок не може бути «розбором»
    missing = sorted({s for s in survivors if s not in known})
    if missing:
        lines += ["", "**Вцілілі мутанти, яких у цьому документі немає** (розберіть їх або вбийте тестом): "
                  + ", ".join(f"`{c}:{n}`" for c, n in missing) + "."]
    else:
        lines += ["", "Кожен вцілілий мутант цього звіту названий у документі."]
    return "\n".join(lines), missing


def package_rows(readme):
    """Рядки таблиці «Пакет | Що в ньому | Рядків» у README: перший стовпець — пакети в зворотних лапках."""
    return re.findall(r"^\| ((?:`[a-z.]+`(?:, )?)+) \|.*\| (\d+) \|$", readme, re.M)


DISCRETIONARY = {"Json.java", "WorkbookCodec.java", "AtomicFile.java"}


def core_split():
    """Ядро без файлів «на розсуд» і без типів-даних (інтерфейси, записи, enum, винятки). Фасади не виключено: це верхня оцінка."""
    core = discretionary = 0
    for dirpath, _, files in os.walk(os.path.join(ROOT, "src/main/java")):
        for name in files:
            if not name.endswith(".java"):
                continue
            path = os.path.join(dirpath, name)
            lines = sum(1 for l in open(path, encoding="utf-8") if l.strip() and not l.strip().startswith(("//", "/*", "*")))
            if name in DISCRETIONARY:
                discretionary += lines
                continue
            text = open(path, encoding="utf-8").read()
            decl = re.search(r"^(?:public\s+|final\s+|abstract\s+|sealed\s+)*(class|interface|record|enum)\s+\w+(.*)", text, re.M)
            is_exception = "Exception" in name or bool(decl and "extends" in decl.group(2) and "Exception" in decl.group(2))
            if (decl and decl.group(1) in ("interface", "record", "enum")) or is_exception:
                continue
            core += lines
    return core, discretionary


def set_row(readme, label, value):
    """Остання клітинка рядка таблиці «Показник | У відгуку | Зараз», що починається з label."""
    return re.sub(rf"^(\| {re.escape(label)} \|[^|]*\| )[^|\n]*( \|)$", lambda m: m.group(1) + value + m.group(2), readme, flags=re.M)


def main():
    out = []
    now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
    commit = git("rev-parse", "--short", "HEAD")
    dirty = "з незакоміченими змінами" if git("status", "--porcelain", "--", "src", "docs", "README.md") else "чисте дерево"
    java = subprocess.run(["java", "-version"], capture_output=True, text=True).stderr.splitlines()[0]
    out.append("# Метрики проєкту\n")
    out.append("Файл пише `scripts/update-metrics.py`; числа вручну не правлять. Це знімок, а не гарантія для пізніших комітів.\n")
    out.append(f"- Згенеровано: {now}, коміт `{commit}` ({dirty}), `{java}`.\n")

    count, failed, skipped = tests()
    out.append("## Тести\n")
    out.append(f"{count} за Surefire (юніт-тести разом із динамічними перевірками корпусу LibreOffice), збоїв {failed}, пропущено {skipped}.\n")

    cov = coverage()
    out.append("## Покриття (JaCoCo)\n")
    if cov:
        bc, bm, lc, lm = cov
        out.append(f"Гілки: {bc} з {bc + bm} ({percent(bc, bc + bm)} %). Рядки: {lc} з {lc + lm} ({percent(lc, lc + lm)} %). "
                   "Число гілок залежить від JDK і збірки (див. JDK у заголовку).\n")
    else:
        out.append("Звіту JaCoCo немає: запустіть `./mvnw -B verify`.\n")

    out.append("## Мутаційні тести (PIT, STRONGER)\n")
    mutations = pit()
    if mutations:
        counts, mtime, survivors = mutations
        total = sum(counts.values())
        detected = counts["KILLED"] + counts["TIMED_OUT"] + counts["MEMORY_ERROR"]
        stale = mtime < newest_source()
        when = datetime.datetime.fromtimestamp(mtime).strftime("%Y-%m-%d %H:%M")
        out.append(f"Звіт від {when}" + ("**. УСТАРІЛО: виробничий код змінено після цього прогону, перезапустіть PIT.**\n" if stale else ".\n"))
        out.append(f"Мутантів {total}: KILLED {counts['KILLED']}, TIMED_OUT {counts['TIMED_OUT']}, MEMORY_ERROR {counts['MEMORY_ERROR']} "
                   f"(PIT зараховує їх виявленими, разом {detected}, {percent(detected, total)} %), SURVIVED {counts['SURVIVED']}, "
                   f"NO_COVERAGE {counts['NO_COVERAGE']}, RUN_ERROR {counts['RUN_ERROR']}. Вцілілих розібрано в `docs/mutation-survivors.md`.\n")
    else:
        out.append("Звіту PIT немає: `./mvnw -B test-compile org.pitest:pitest-maven:mutationCoverage` (JDK 21, ~20 хвилин).\n")

    if mutations:
        doc_path = os.path.join(ROOT, "docs/mutation-survivors.md")
        doc = open(doc_path, encoding="utf-8").read()
        block, missing = survivors_block(counts, survivors, mtime, doc, stale)
        new = re.sub(r"(<!-- metrics:begin -->).*?(<!-- metrics:end -->)", lambda m: m.group(1) + "\n" + block + "\n" + m.group(2), doc, flags=re.S)
        open(doc_path, "w", encoding="utf-8").write(new)
        if missing:
            print("УВАГА: вцілілі мутанти без розбору в docs/mutation-survivors.md:", missing, file=sys.stderr)
        out.append(f"Вцілілих без розбору в `docs/mutation-survivors.md`: {len(missing)}.\n")

    readme_path = os.path.join(ROOT, "README.md")
    readme = open(readme_path, encoding="utf-8").read()
    out.append("## Рядки коду (`src/main/java`, без порожніх і коментарних)\n")
    out.append("| Пакет | Рядків |\n| --- | ---: |")
    sums = {}
    for names, old in package_rows(readme):
        packages = [n.strip("`") for n in names.split(", ")]
        # підпакет уже входить у суму батьківського каталогу (eval.functions у eval): двічі його не рахують
        packages = [p for p in packages if not any(p != q and p.startswith(q + ".") for q in packages)]
        value = sum(loc(os.path.join(ROOT, "src/main/java/formulaengine", *p.split("."))) for p in packages)
        sums[names] = value
        out.append(f"| {names} | {value} |")
        readme = re.sub(rf"^(\| {re.escape(names)} \|.*\| )\d+( \|)$", rf"\g<1>{value}\2", readme, flags=re.M)
    total_loc = loc(os.path.join(ROOT, "src/main/java"))
    out.append(f"| Разом (`src/main/java`) | {total_loc} |\n")
    readme = re.sub(r"^(\| Разом \| \| )\d+( \|)$", rf"\g<1>{total_loc}\2", readme, flags=re.M)
    readme = re.sub(r"(Увесь `src/main/java`[^|\n]*?— )\d+( рядок)", rf"\g<1>{total_loc}\2", readme)
    readme = re.sub(r"^(\| Увесь `src/main/java` \| \d+ \| )\d+( \|)$", rf"\g<1>{total_loc}\2", readme, flags=re.M)
    core, discretionary = core_split()
    readme = set_row(readme, "Ядро за класифікацією відгуку: лише «ядро»", f"≈ {core} (без файлів «на розсуд» і типів-даних)")
    readme = set_row(readme, "Ядро за класифікацією відгуку: разом із файлами «на розсуд»", f"≈ {core + discretionary}")
    readme = set_row(readme, "Тести", str(count))
    if cov:
        readme = set_row(readme, "Покриття гілок", f"{percent(bc, bc + bm)} % ({bc} з {bc + bm})".replace(".", ","))
    if mutations:
        readme = set_row(readme, "Мутаційне тестування (PIT, STRONGER)",
                         f"{percent(detected, total)} % ({detected} з {total}), вижило {counts['SURVIVED']}, усі розібрані".replace(".", ","))
    # речення «Показники» вгорі README: число тестів, покриття й PIT (раніше воно відставало від таблиці на одиницю)
    readme = re.sub(r"\d+ тест, покриття гілок", f"{count} тест, покриття гілок", readme)
    if cov:
        readme = re.sub(r"(покриття гілок )[\d,]+( %)", rf"\g<1>{percent(bc, bc + bm)}\2".replace(".", ","), readme, count=1)
    if mutations:
        readme = re.sub(r"(, PIT )[\d,]+( % \(мутатори)", rf"\g<1>{percent(detected, total)}\2".replace(".", ","), readme, count=1)
    out.append(f"Ядро (оцінка за типом оголошення): {core} рядків; разом із файлами «на розсуд» ({discretionary}): {core + discretionary}.\n")
    open(readme_path, "w", encoding="utf-8").write(readme)

    with open(os.path.join(ROOT, "docs/metrics.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(out))
    print(f"docs/metrics.md оновлено; рядків коду {total_loc}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
