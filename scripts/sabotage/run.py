#!/usr/bin/env python3
"""Прогін накопичених саботажів: кожна зміна з `sabotages.json` вноситься в копію вихідного коду, і запускається
повний набір тестів. Спершу набір запускається на цілому коді (він має пройти). Саботаж «спійманий», якщо хоч один тест упав (або не
скомпілювалося — тоді він позначається INVALID). Якщо тести пройшли — саботаж ВИЖИВ, і скрипт завершується з кодом 1; саботаж із полем `equivalent` (причина, чому
поведінка не змінюється) після проходження позначається EQUIVALENT і не вважається виживанням.

Використання (з кореня проєкту, потрібні Python 3, JDK 21 і Maven з уже завантаженими залежностями):

    python3 scripts/sabotage/run.py                    # усі саботажі
    python3 scripts/sabotage/run.py --only N01 R4-B06  # окремі
    python3 scripts/sabotage/run.py --fast             # швидкий режим (той самий вердикт, менше часу на спіймані)
    python3 scripts/sabotage/run.py --shard 1/4        # кожен четвертий, починаючи з першого (для паралельних машин)

Результати дописуються у `target/sabotage-results.json`; вже оброблені ідентифікатори пропускаються
(`--again` запускає їх заново). Файл `sabotages.json` — список {id, round, file, kind, hunks: [[було, стало], ...]};
«було» має входити у файл рівно один раз. Тести використовують випадкові дані (jqwik), тож саботаж, спійманий
лише випадковим прикладом, може в іншому прогоні вижити: такі випадки слід перевіряти кількома запусками.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import time

META_TESTS = {'ReadmeMetricsTest', 'TraceabilityTest'}
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))


def run_tests(work, timeout, online, select=None):
    # `mvn` з PATH, а якщо його немає — обгортка проєкту (для неї у копію кладеться `.mvn`)
    maven = shutil.which('mvn') or os.path.join(ROOT, 'mvnw')
    command = [maven, '-B', '-q', 'test'] if online else [maven, '-B', '-o', '-q', 'test']
    if select:  # швидкий етап: лише тести пакета саботажу й пакета workbook, без диференційних і бенчмарку
        command += [f'-Dtest={select}', '-Dsurefire.failIfNoSpecifiedTests=false']
    try:
        process = subprocess.run(command, cwd=work, capture_output=True, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return 'CAUGHT', 'timeout', []
    output = process.stdout + process.stderr
    if process.returncode == 0:
        return 'SURVIVED', '', []
    if 'COMPILATION ERROR' in output:
        return 'INVALID', 'compilation error', []
    failed = sorted(set(re.findall(r'\[ERROR\]\s+(\w+)\.(\w+)', output)))
    # ReadmeMetricsTest і TraceabilityTest звіряють документацію з кодом (рядки, ідентифікатори), а не поведінку: саботаж, що лише
    # змінив число рядків, ними «ловиться» без жодної перевірки результату, тож таке падіння не рахується спійманим
    if failed and all(cls in META_TESTS for cls, _ in failed):
        return 'SURVIVED', 'упав лише тест документації', []
    return 'CAUGHT', '', [f'{cls}.{method}' for cls, method in failed][:5]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--only', nargs='*', default=[])
    parser.add_argument('--shard', default='1/1', help='i/n: брати кожен n-й саботаж, починаючи з i-го')
    parser.add_argument('--work', default=os.path.join(ROOT, 'target', 'sabotage-work'))
    parser.add_argument('--results', default=os.path.join(ROOT, 'target', 'sabotage-results.json'))
    parser.add_argument('--sabotages', default=os.path.join(os.path.dirname(__file__), 'sabotages.json'),
                        help='файл із саботажами (за замовчуванням sabotages.json поруч зі скриптом)')
    parser.add_argument('--timeout', type=int, default=900)
    parser.add_argument('--again', action='store_true')
    parser.add_argument('--fast', action='store_true',
                        help='спершу лише тести пакета саботажу й workbook; повний набір — тільки для тих, що вижили')
    parser.add_argument('--online', action='store_true', help='без -o: Maven може завантажувати залежності')
    args = parser.parse_args()

    with open(args.sabotages, encoding='utf-8') as f:
        sabotages = json.load(f)
    index, count = (int(part) for part in args.shard.split('/'))
    sabotages = [s for i, s in enumerate(sabotages) if i % count == index - 1]
    if args.only:
        sabotages = [s for s in sabotages if s['id'] in args.only]

    results = {}
    if os.path.exists(args.results):
        with open(args.results, encoding='utf-8') as f:
            results = json.load(f)

    if os.path.exists(args.work):
        shutil.rmtree(args.work)
    os.makedirs(args.work)
    shutil.copytree(os.path.join(ROOT, 'src'), os.path.join(args.work, 'src'))
    for name in ('pom.xml', 'README.md'):
        shutil.copy(os.path.join(ROOT, name), os.path.join(args.work, name))
    shutil.copytree(os.path.join(ROOT, '.mvn'), os.path.join(args.work, '.mvn'))
    shutil.copytree(os.path.join(ROOT, 'docs'), os.path.join(args.work, 'docs'))  # TraceabilityTest читає документи
    verdict, detail, failed = run_tests(args.work, args.timeout, args.online)
    if verdict != 'SURVIVED':  # без саботажу набір має проходити, інакше «спійманий» нічого не означає
        print('набір тестів не проходить на цілому коді:', verdict, detail, ', '.join(failed))
        sys.exit(2)

    for sabotage in sabotages:
        sid = sabotage['id']
        if sid in results and not args.again:
            continue
        target = os.path.join(args.work, sabotage['file'])
        original = os.path.join(ROOT, sabotage['file'])
        with open(original, encoding='utf-8') as f:
            text = f.read()
        for old, new in sabotage['hunks']:
            if text.count(old) != 1:
                if sabotage.get('equivalent'):  # кандидат застарів і так позначений: не рахуємо його ні вижилим, ні застарілим
                    results[sid] = {'verdict': 'EQUIVALENT', 'detail': sabotage['equivalent']}
                else:
                    results[sid] = {'verdict': 'STALE', 'detail': f'the original text occurs {text.count(old)} times'}
                break
            text = text.replace(old, new)
        else:
            with open(target, 'w', encoding='utf-8') as f:
                f.write(text)
            started = time.time()
            select = None
            if args.fast:
                package = sabotage['file'].split('/formulaengine/')[1].split('/')[0]
                select = ','.join(sorted({f'formulaengine/{package}/**/*', 'formulaengine/workbook/**/*'}))
            verdict, detail, failed = run_tests(args.work, args.timeout, args.online, select)
            if select and verdict == 'SURVIVED':  # швидкий етап не впіймав: перевіряємо повним набором
                verdict, detail, failed = run_tests(args.work, args.timeout, args.online)
            shutil.copyfile(original, target)  # назад до цілого коду
            if verdict == 'SURVIVED' and sabotage.get('equivalent'):
                verdict, detail = 'EQUIVALENT', sabotage['equivalent']  # доведено, що поведінка не змінюється
            results[sid] = {'verdict': verdict, 'detail': detail, 'by': failed, 'seconds': round(time.time() - started)}
        print(f"{sid:12} {results[sid]['verdict']:9} {', '.join(results[sid].get('by', []))[:100]}", flush=True)
        os.makedirs(os.path.dirname(args.results), exist_ok=True)
        with open(args.results, 'w', encoding='utf-8') as f:
            json.dump(results, f, ensure_ascii=False, indent=1)

    total = {}
    for result in results.values():
        total[result['verdict']] = total.get(result['verdict'], 0) + 1
    print('\nпідсумок:', ', '.join(f'{k}: {v}' for k, v in sorted(total.items())))
    survivors = sorted(sid for sid, r in results.items() if r['verdict'] == 'SURVIVED')
    if survivors:
        print('вижили:', ', '.join(survivors))
        sys.exit(1)


if __name__ == '__main__':
    main()
