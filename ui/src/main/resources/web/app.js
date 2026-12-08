'use strict';

const COLS = 26, ROWS = 60;
const $ = id => document.getElementById(id);
const letters = n => { let s = ''; for (; n > 0; n = Math.floor((n - 1) / 26)) s = String.fromCharCode(65 + (n - 1) % 26) + s; return s; };
const addr = (c, r) => letters(c) + r;
const colNumber = s => [...s].reduce((n, ch) => n * 26 + ch.charCodeAt(0) - 64, 0);
const parseAddr = a => { const m = /^([A-Z]+)(\d+)$/.exec(a); return { c: colNumber(m[1]), r: +m[2] }; };
const escapeHtml = s => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

let state = null;
let cells = new Map();      // адреса -> {input, display, kind, formula}
let sel = { c: 1, r: 1 };   // активна клітинка
let anchor = { c: 1, r: 1 }; // початок виділеного діапазону
let tds = new Map();        // адреса -> <td>
let editor = null;          // редактор у клітинці: {td, input, mirror, c, r, committing}
let copied = null;          // {sheet, box} — внутрішній буфер копіювання
let lastRecalc = null;      // підсумок останньої операції для вкладки «Перерахунок»

const boxOf = () => ({ c1: Math.min(anchor.c, sel.c), r1: Math.min(anchor.r, sel.r), c2: Math.max(anchor.c, sel.c), r2: Math.max(anchor.r, sel.r) });
const isSingle = b => b.c1 === b.c2 && b.r1 === b.r2;
const rangeStr = b => isSingle(b) ? addr(b.c1, b.r1) : `${addr(b.c1, b.r1)}:${addr(b.c2, b.r2)}`;
const inBox = (b, c, r) => c >= b.c1 && c <= b.c2 && r >= b.r1 && r <= b.r2;

// Назва книги береться з адреси: /book.html?name=Бюджет. Усі запити йдуть до цієї книги.
const BOOK = new URLSearchParams(location.search).get('name');
if (!BOOK) location.replace('/');
document.title = (BOOK || '') + ' — Formula Engine';

async function call(method, path, params = {}, body) {
  const url = '/api/b/' + encodeURIComponent(BOOK) + path.slice('/api'.length) + '?' + new URLSearchParams(params);
  const res = await fetch(url, { method, body });
  const type = res.headers.get('Content-Type') || '';
  const data = type.includes('json') ? await res.json() : await res.blob();
  if (!res.ok) { say(data.error || res.statusText, 'error'); return null; }
  return data;
}

// Мітки операцій приходять з бібліотеки англійською: перекладаємо для показу, самі мітки не змінюємо.
const LABELS = [
  [/^Set (.+)$/, 'Запис $1'], [/^Add sheet (.+)$/, 'Додано аркуш $1'],
  [/^Insert (\d+) row\(s\) at (\d+)$/, 'Вставлено рядків: $1 (перед $2)'], [/^Insert (\d+) column\(s\) at (\d+)$/, 'Вставлено колонок: $1 (перед $2)'],
  [/^Delete (\d+) row\(s\) at (\d+)$/, 'Видалено рядків: $1 (з $2)'], [/^Delete (\d+) column\(s\) at (\d+)$/, 'Видалено колонок: $1 (з $2)'],
  [/^Fill (.+)$/, 'Заповнення $1'], [/^Restore (.+)$/, 'Відновлення версії $1'], [/^Clear (.+)$/, 'Очищено $1'],
];
const label = text => { for (const [re, to] of LABELS) if (re.test(text)) return text.replace(re, to); return text; };

function say(text, kind = '') { const m = $('message'); m.textContent = text || ''; m.className = kind; }

// ---- пояснення помилок (правила — у docs/deviations.md)

const ERROR_HINTS = {
  '#DIV/0!': 'Ділення на нуль (також 0^-1). Правило DEV-13.',
  '#VALUE!': 'Аргумент не вдалося перетворити на потрібний тип: текст у число (DEV-03) або у логічне значення (DEV-04).',
  '#REF!': 'Посилання на аркуш, якого немає (DEV-25), або на клітинку, що зникла після видалення рядка чи колонки (DEV-29).',
  '#NAME?': 'Невідома функція: рушій не знає такого імені (DEV-10).',
  '#NUM!': 'Число поза допустимою областю: переповнення, корінь із від\'ємного, від\'ємна основа з дробовим степенем (DEV-13).',
  '#N/A': 'Значення не знайдено: MATCH або VLOOKUP не мають збігу (DEV-19).',
  '#CIRC!': 'Клітинка входить у цикл: формули посилаються одна на одну (DEV-01). Усі учасники циклу дають цю помилку.',
};

// ---- сітка

function buildGrid() {
  const grid = $('grid'); grid.textContent = ''; tds.clear();
  const head = grid.createTHead().insertRow();
  head.appendChild(Object.assign(document.createElement('th'), { className: 'rowhead' }));
  for (let c = 1; c <= COLS; c++) { const th = document.createElement('th'); th.textContent = letters(c); th.dataset.col = c; head.appendChild(th); }
  const body = grid.createTBody();
  for (let r = 1; r <= ROWS; r++) {
    const tr = body.insertRow();
    const rh = document.createElement('th'); rh.className = 'rowhead'; rh.textContent = r; rh.dataset.row = r; tr.appendChild(rh);
    for (let c = 1; c <= COLS; c++) { const td = tr.insertCell(); td.dataset.c = c; td.dataset.r = r; tds.set(addr(c, r), td); }
  }
}

function render() {
  editor = null; hideAutocomplete(); hideTip();
  cells = new Map(state.cells.map(c => [c.a, c]));
  const changed = new Set((state.changed || []).filter(ref => ref.startsWith(state.sheet + '!')).map(ref => ref.slice(state.sheet.length + 1)));
  for (const [a, td] of tds) {
    const cell = cells.get(a);
    td.textContent = cell ? cell.display : '';
    td.className = (cell ? cell.kind : '') + (changed.has(a) ? ' flash' : '');
    td.title = cell && cell.formula && cell.kind !== 'error' ? cell.input : '';
  }
  markSelection();
  $('undo').disabled = !state.canUndo;
  $('redo').disabled = !state.canRedo;
  $('undo').setAttribute('aria-label', state.undoLabel ? 'Скасувати: ' + label(state.undoLabel) : 'Нічого скасовувати');
  $('redo').setAttribute('aria-label', state.redoLabel ? 'Повторити: ' + label(state.redoLabel) : 'Нічого повторювати');
  renderSheets(); renderHistory(); renderVersions(); renderRecalc();
}

function markSelection() {
  document.querySelectorAll('td.selected, td.inrange').forEach(td => td.classList.remove('selected', 'inrange'));
  document.querySelectorAll('th.active').forEach(th => th.classList.remove('active'));
  const b = boxOf();
  if (!isSingle(b)) for (let c = b.c1; c <= b.c2; c++) for (let r = b.r1; r <= b.r2; r++) tds.get(addr(c, r))?.classList.add('inrange');
  const a = addr(sel.c, sel.r), td = tds.get(a);
  if (td) { td.classList.add('selected'); td.scrollIntoView({ block: 'nearest', inline: 'nearest' }); }
  document.querySelector(`th[data-col="${sel.c}"]`)?.classList.add('active');
  document.querySelector(`th[data-row="${sel.r}"]`)?.classList.add('active');
  $('address').textContent = rangeStr(b);
  if (!editor) { loadBar(); showDependencies(); }
  paintCopied();
}

function setBar(text) { $('bar').value = text; syncMirror($('bar'), $('barMirror')); }
function loadBar() {
  const cell = cells.get(addr(sel.c, sel.r));
  setBar(cell ? cell.input : '');
  setRejected(false);
}
function setRejected(on) {
  $('barWrap').classList.toggle('rejected', on);
  editor?.input.closest('.hl').classList.toggle('rejected', on);
}

// ---- залежності: що читає формула і на що впливає клітинка

const REF = /\[\.\$?([A-Z]+)\$?(\d+)(?::\.\$?([A-Z]+)\$?(\d+))?\]/g;
function refsOf(input) {
  if (!input || input[0] !== '=') return [];
  return [...input.matchAll(REF)].map(m => {
    const c1 = colNumber(m[1]), r1 = +m[2], c2 = m[3] ? colNumber(m[3]) : c1, r2 = m[4] ? +m[4] : r1;
    return { start: m.index, end: m.index + m[0].length, c1: Math.min(c1, c2), r1: Math.min(r1, r2), c2: Math.max(c1, c2), r2: Math.max(r1, r2) };
  });
}
function showDependencies() {
  document.querySelectorAll('td.reads, td.affects').forEach(td => td.classList.remove('reads', 'affects'));
  const reads = [], affects = [], here = addr(sel.c, sel.r), cell = cells.get(here);
  if (isSingle(boxOf())) {
    for (const box of refsOf(cell?.input)) for (let c = box.c1; c <= Math.min(box.c2, COLS); c++) for (let r = box.r1; r <= Math.min(box.r2, ROWS); r++) {
      tds.get(addr(c, r))?.classList.add('reads'); reads.push(addr(c, r));
    }
    for (const [a, other] of cells) {
      if (a !== here && refsOf(other.input).some(box => inBox(box, sel.c, sel.r))) { tds.get(a)?.classList.add('affects'); affects.push(a); }
    }
  }
  const chip = (cls, title, list) => list.length
    ? `<span><span class="chip ${cls}">${title}</span> ${list.length > 8 ? list.slice(0, 8).join(', ') + ' … (' + list.length + ')' : list.join(', ')}</span>` : '';
  const hint = cell && cell.kind === 'error' && ERROR_HINTS[cell.display]
    ? `<span><span class="chip err">${escapeHtml(cell.display)}</span> ${escapeHtml(ERROR_HINTS[cell.display])}</span>` : '';
  $('deps').innerHTML = chip('reads', 'читає', reads) + chip('affects', 'впливає на', affects) + hint;
}

// ---- копіювання діапазонів

function paintCopied() {
  document.querySelectorAll('td.cp').forEach(td => td.classList.remove('cp', 'cp-t', 'cp-b', 'cp-l', 'cp-r'));
  if (!copied || copied.sheet !== state.sheet) return;
  const b = copied.box;
  for (let c = b.c1; c <= b.c2; c++) for (let r = b.r1; r <= b.r2; r++) {
    const td = tds.get(addr(c, r)); if (!td) continue;
    td.classList.add('cp');
    if (r === b.r1) td.classList.add('cp-t');
    if (r === b.r2) td.classList.add('cp-b');
    if (c === b.c1) td.classList.add('cp-l');
    if (c === b.c2) td.classList.add('cp-r');
  }
}

function copySelection() {
  const b = boxOf();
  copied = { sheet: state.sheet, box: b };
  const rows = [];
  for (let r = b.r1; r <= b.r2; r++) {
    const row = []; for (let c = b.c1; c <= b.c2; c++) row.push(cells.get(addr(c, r))?.input ?? ''); rows.push(row.join('\t'));
  }
  navigator.clipboard?.writeText(rows.join('\n')).catch(() => { /* внутрішній буфер усе одно працює */ });
  paintCopied(); say(`Скопійовано ${rangeStr(b)}. Виділіть клітинку й натисніть Ctrl+V.`);
}

async function pasteSelection() {
  if (!copied) { say('Спершу скопіюйте діапазон (Ctrl+C).', 'error'); return; }
  if (copied.sheet !== state.sheet) { say('Вставка між аркушами поки не підтримується: бібліотека заповнює діапазон в межах одного аркуша.', 'error'); return; }
  const src = copied.box, now = boxOf();
  const w = src.c2 - src.c1 + 1, h = src.r2 - src.r1 + 1;
  const target = (now.c2 - now.c1 + 1 > w || now.r2 - now.r1 + 1 > h)
    ? now : { c1: now.c1, r1: now.r1, c2: now.c1 + w - 1, r2: now.r1 + h - 1 };
  if (target.c2 > COLS || target.r2 > ROWS) { say('Діапазон вставки виходить за межі видимої сітки.', 'error'); return; }
  const next = await call('POST', '/api/fill', { sheet: state.sheet, source: rangeStr(src), target: rangeStr(target) });
  if (!next) return;
  anchor = { c: target.c1, r: target.r1 }; sel = { c: target.c2, r: target.r2 };
  apply(next, `Вставлено в ${rangeStr(target)}: відносні посилання зсунуто`);
}

async function clearSelection() {
  const b = boxOf();
  if (isSingle(b)) { await commit('', sel.c, sel.r); return; }
  if (![...cells.keys()].some(a => { const p = parseAddr(a); return inBox(b, p.c, p.r); })) return;
  apply(await call('POST', '/api/clear', { sheet: state.sheet, range: rangeStr(b) }), `Очищено ${rangeStr(b)}`);
}

// ---- підсвітка посилань у формулі (однаковий колір у тексті й на сітці)

function refColors(text) { return refsOf(text).map((box, i) => ({ ...box, idx: i % 6 })); }
function highlightHtml(text) {
  let html = '', pos = 0;
  for (const t of refColors(text)) {
    html += escapeHtml(text.slice(pos, t.start)) + `<span class="r${t.idx}">${escapeHtml(text.slice(t.start, t.end))}</span>`;
    pos = t.end;
  }
  return html + escapeHtml(text.slice(pos)) + '​';
}
function syncMirror(input, mirror) { mirror.innerHTML = highlightHtml(input.value); mirror.scrollLeft = input.scrollLeft; }
function clearRefColors() { document.querySelectorAll('td[class*="ref"]').forEach(td => { td.className = td.className.replace(/\bref\d\b/g, '').trim(); }); }
function paintRefColors(text) {
  clearRefColors();
  for (const t of refColors(text)) for (let c = t.c1; c <= Math.min(t.c2, COLS); c++) for (let r = t.r1; r <= Math.min(t.r2, ROWS); r++) tds.get(addr(c, r))?.classList.add('ref' + t.idx);
}

// ---- автодоповнення функцій

const FUNCTIONS = [
  ['ABS', 'модуль числа'], ['AND', 'усі умови істинні'], ['AVERAGE', 'середнє арифметичне'], ['AVERAGEIF', 'середнє за умовою'],
  ['COUNT', 'кількість чисел'], ['COUNTA', 'кількість непорожніх'], ['COUNTIF', 'кількість за умовою'], ['DATE', 'дата з року, місяця й дня'],
  ['EXACT', 'точне порівняння текстів'], ['FALSE', 'логічне хибно'], ['FIND', 'позиція підрядка (з урахуванням регістру)'],
  ['IF', 'умовне значення'], ['INDEX', 'значення за номером рядка й колонки'], ['INT', 'ціла частина (вниз)'], ['ISBLANK', 'клітинка порожня'],
  ['ISERROR', 'значення є помилкою'], ['LARGE', 'k-те найбільше'], ['LEFT', 'перші символи тексту'], ['LEN', 'довжина тексту'],
  ['LOWER', 'малі літери'], ['MATCH', 'позиція значення в діапазоні'], ['MAX', 'найбільше число'], ['MEDIAN', 'медіана'],
  ['MID', 'частина тексту'], ['MIN', 'найменше число'], ['MOD', 'остача від ділення'], ['OR', 'хоча б одна умова істинна'],
  ['PRODUCT', 'добуток чисел'], ['RANK', 'місце числа в списку'], ['REPT', 'повторити текст'], ['RIGHT', 'останні символи тексту'],
  ['ROUND', 'округлення'], ['ROUNDDOWN', 'округлення вниз за модулем'], ['ROUNDUP', 'округлення вгору за модулем'], ['SMALL', 'k-те найменше'],
  ['SQRT', 'квадратний корінь'], ['SUBSTITUTE', 'заміна тексту'], ['SUM', 'сума чисел'], ['SUMIF', 'сума за умовою'],
  ['SUMPRODUCT', 'сума добутків діапазонів'], ['TRIM', 'прибрати зайві пробіли'], ['TRUE', 'логічне істина'], ['UPPER', 'великі літери'],
  ['VLOOKUP', 'пошук у першій колонці таблиці'],
];
let ac = null; // {items, index, input, start}

function hideAutocomplete() { ac = null; $('ac').hidden = true; }
function updateAutocomplete(input) {
  hideAutocomplete();
  const pos = input.selectionStart, text = input.value.slice(0, pos);
  if (text[0] !== '=' || input.selectionEnd !== pos) return;
  if ((text.match(/\[/g) || []).length > (text.match(/\]/g) || []).length || (text.match(/"/g) || []).length % 2) return;
  const m = /(?:^|[^A-Za-z0-9_.$\]])([A-Za-z][A-Za-z0-9_.]*)$/.exec(text);
  if (!m) return;
  const prefix = m[1].toUpperCase();
  const items = FUNCTIONS.filter(([name]) => name.startsWith(prefix));
  if (!items.length || (items.length === 1 && items[0][0] === prefix && input.value[pos] === '(')) return;
  ac = { items, index: 0, input, start: pos - m[1].length };
  renderAutocomplete();
}
function renderAutocomplete() {
  const box = $('ac'); box.textContent = '';
  ac.items.forEach(([name, text], i) => {
    const row = document.createElement('div'); row.setAttribute('role', 'option'); row.setAttribute('aria-selected', i === ac.index);
    row.append(Object.assign(document.createElement('b'), { textContent: name }), Object.assign(document.createElement('span'), { textContent: text }));
    row.onmousedown = e => { e.preventDefault(); ac.index = i; acceptAutocomplete(); };
    box.appendChild(row);
  });
  const rect = ac.input.getBoundingClientRect();
  box.style.left = Math.min(rect.left + 8, window.innerWidth - 370) + 'px'; box.style.top = rect.bottom + 4 + 'px';
  box.hidden = false;
  box.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: 'nearest' });
}
function acceptAutocomplete() {
  const { items, index, input, start } = ac, name = items[index][0], pos = input.selectionStart;
  const insert = name === 'TRUE' || name === 'FALSE' ? name + '()' : name + '(';
  input.value = input.value.slice(0, start) + insert + input.value.slice(pos);
  input.setSelectionRange(start + insert.length, start + insert.length);
  onEditorInput(input);
}
// true, якщо клавішу оброблено списком
function autocompleteKey(e) {
  if (!ac) return false;
  if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
    e.preventDefault(); ac.index = (ac.index + (e.key === 'ArrowDown' ? 1 : ac.items.length - 1)) % ac.items.length; renderAutocomplete(); return true;
  }
  if (e.key === 'Tab' || e.key === 'Enter') { e.preventDefault(); acceptAutocomplete(); return true; }
  if (e.key === 'Escape') { e.preventDefault(); hideAutocomplete(); return true; }
  return false;
}

// ---- підказки до помилок при наведенні

function hideTip() { $('tip').hidden = true; }
$('grid').addEventListener('mouseover', e => {
  const td = e.target.closest('td.error'), hint = td && ERROR_HINTS[td.textContent];
  if (!hint) { hideTip(); return; }
  const tip = $('tip'); tip.textContent = '';
  tip.append(Object.assign(document.createElement('strong'), { textContent: td.textContent }), hint);
  const rect = td.getBoundingClientRect();
  tip.style.left = Math.min(rect.left, window.innerWidth - 340) + 'px'; tip.style.top = rect.bottom + 6 + 'px'; tip.hidden = false;
});
$('grid').addEventListener('mouseleave', hideTip);

// ---- редагування: рядок формул і редактор у клітинці

function onEditorInput(input) {
  syncMirror(input, input === $('bar') ? $('barMirror') : editor.mirror);
  if (editor && input === editor.input) setBar(input.value);
  else if (editor) { editor.input.value = input.value; syncMirror(editor.input, editor.mirror); }
  paintRefColors(input.value);
  setRejected(false);
  updateAutocomplete(input);
}

function startEdit(initial, c = sel.c, r = sel.r) {
  if (editor) return;
  const a = addr(c, r), td = tds.get(a); if (!td) return;
  const text = initial ?? (cells.get(a)?.input ?? '');
  document.querySelectorAll('td.reads, td.affects').forEach(x => x.classList.remove('reads', 'affects'));
  const wrap = document.createElement('div'); wrap.className = 'cell-editor';
  const hl = document.createElement('div'); hl.className = 'hl';
  const mirror = document.createElement('div'); mirror.className = 'mirror'; mirror.setAttribute('aria-hidden', 'true');
  const input = document.createElement('input'); input.type = 'text'; input.spellcheck = false; input.autocomplete = 'off'; input.setAttribute('aria-label', 'Редагування ' + a);
  hl.append(mirror, input); wrap.appendChild(hl);
  td.textContent = ''; td.classList.add('editing'); td.appendChild(wrap);
  editor = { td, input, mirror, c, r, committing: false };
  input.value = text;
  input.addEventListener('input', () => onEditorInput(input));
  input.addEventListener('scroll', () => { mirror.scrollLeft = input.scrollLeft; });
  input.addEventListener('keydown', e => editorKey(e));
  input.addEventListener('blur', () => { if (editor && editor.input === input && !editor.committing) finishEdit(null); });
  input.focus(); input.setSelectionRange(text.length, text.length);
  onEditorInput(input);
}

function endEdit() {
  if (!editor) return;
  const { td, c, r } = editor; editor = null;
  td.classList.remove('editing'); td.textContent = cells.get(addr(c, r))?.display ?? '';
  hideAutocomplete(); clearRefColors(); markSelection();
}

// move: [dc, dr] — куди перейти після збереження; null — лишитись (втрата фокуса)
async function finishEdit(move) {
  const ed = editor; if (!ed) return;
  ed.committing = true;
  const ok = await commit(ed.input.value, ed.c, ed.r, 'cell');
  if (!ok) { if (editor === ed) ed.committing = false; return; }
  endEdit();
  if (move) select(ed.c + move[0], ed.r + move[1]);
}

function editorKey(e) {
  if (autocompleteKey(e)) return;
  if (e.key === 'Enter') { e.preventDefault(); finishEdit([0, 1]); }
  else if (e.key === 'Tab') { e.preventDefault(); finishEdit([e.shiftKey ? -1 : 1, 0]); }
  else if (e.key === 'Escape') { e.preventDefault(); if (editor) editor.committing = true; endEdit(); loadBar(); say(''); }
}

async function commit(text, c = sel.c, r = sel.r, via = 'bar') {
  const a = addr(c, r), before = cells.get(a)?.input ?? '';
  if (text === before) { say(''); return true; }
  const next = text === ''
    ? await call('DELETE', '/api/cell', { sheet: state.sheet, addr: a })
    : await call('PUT', '/api/cell', { sheet: state.sheet, addr: a }, text);
  if (!next) return false;
  if (next.rejected) {
    state = next; render();
    sel = { c, r }; anchor = { c, r }; markSelection();
    const pos = next.rejected.position;
    let input = $('bar');
    if (via === 'cell') { startEdit(text, c, r); input = editor.input; } else setBar(text);
    setRejected(true);
    input.focus(); input.setSelectionRange(pos, Math.min(pos + 1, text.length));
    say(`Формулу відхилено (позиція ${pos}): ${next.rejected.message}. Клітинка не змінилась.`, 'error');
    return false;
  }
  apply(next, '');
  return true;
}

// ---- аркуші, історія, версії, перерахунок

// Порядок вкладок живе лише в браузері (бібліотека порядку аркушів не зберігає).
const ORDER_KEY = 'formulaengine.sheetOrder';
function sheetOrder() {
  let saved = [];
  try { saved = JSON.parse(localStorage.getItem(ORDER_KEY)) || []; } catch (e) { /* без збереження */ }
  return [...saved.filter(n => state.sheets.includes(n)), ...state.sheets.filter(n => !saved.includes(n))];
}
function moveSheet(name, before) {
  const order = sheetOrder().filter(n => n !== name);
  order.splice(before === null ? order.length : order.indexOf(before), 0, name);
  try { localStorage.setItem(ORDER_KEY, JSON.stringify(order)); } catch (e) { /* без збереження */ }
  renderSheets();
}

function renderSheets() {
  const nav = $('sheets'); nav.textContent = '';
  let dragged = null;
  for (const name of sheetOrder()) {
    const b = document.createElement('button'); b.textContent = name; b.draggable = true;
    b.title = 'Перетягніть, щоб змінити порядок вкладок';
    if (name === state.sheet) b.setAttribute('aria-current', 'true');
    b.onclick = () => load(name);
    b.ondragstart = e => { dragged = name; e.dataTransfer.effectAllowed = 'move'; e.dataTransfer.setData('text/plain', name); };
    b.ondragover = e => { if (dragged && dragged !== name) { e.preventDefault(); b.classList.add('drop'); } };
    b.ondragleave = () => b.classList.remove('drop');
    b.ondrop = e => { e.preventDefault(); if (dragged && dragged !== name) moveSheet(dragged, name); dragged = null; };
    b.ondragend = () => { dragged = null; nav.querySelectorAll('.drop').forEach(x => x.classList.remove('drop')); };
    nav.appendChild(b);
  }
  nav.ondragover = e => { if (dragged && e.target === nav) e.preventDefault(); };
  nav.ondrop = e => { if (dragged && e.target === nav) { e.preventDefault(); moveSheet(dragged, null); dragged = null; } };
}

function renderHistory() {
  const p = $('panelHistory'); p.textContent = '';
  if (!state.history.length) { p.innerHTML = '<p class="muted">Історія порожня.</p>'; return; }
  const ol = document.createElement('ol'); ol.className = 'history';
  state.history.forEach(item => { const li = document.createElement('li'); li.textContent = label(item); ol.appendChild(li); });
  p.append(Object.assign(document.createElement('p'), { className: 'muted', textContent: 'Від найновішої операції:' }), ol);
}

function renderVersions() {
  const p = $('panelVersions'); p.textContent = '';
  if (!state.versions.length) { p.innerHTML = '<p class="muted">Версій ще немає. Натисніть «Зберегти версію».</p>'; return; }
  for (const v of [...state.versions].reverse()) {
    const div = document.createElement('div'); div.className = 'version';
    const name = document.createElement('strong'); name.textContent = `${v.id}. ${v.name}`;
    const info = document.createElement('span'); info.className = 'muted'; info.textContent = `клітинок: ${v.cells}`;
    const actions = document.createElement('div'); actions.className = 'actions';
    const diff = document.createElement('button'); diff.textContent = 'Різниця з поточним';
    diff.onclick = () => showDiff(v, div);
    const restore = document.createElement('button'); restore.textContent = 'Відновити';
    restore.onclick = () => restoreVersion(v);
    actions.append(diff, restore); div.append(name, info, actions); p.appendChild(div);
  }
}

// Що саме змінилось після останньої операції: клітинки, чиє значення справді інше.
function renderRecalc() {
  const p = $('panelRecalc'); p.textContent = '';
  if (!lastRecalc) { p.innerHTML = '<p class="muted">Змініть будь-яку клітинку: тут видно, які значення перерахував рушій.</p>'; return; }
  const r = lastRecalc;
  p.append(Object.assign(document.createElement('p'), { textContent: `Змінили значення: ${r.changed} клітинок. Формул у книзі: ${r.formulas}, решта клітинок лишилась як була.` }));
  const cut = s => s === '' ? '∅' : s.length > 16 ? s.slice(0, 15) + '…' : s;
  for (const item of r.items) {
    const b = document.createElement('button'); b.className = 'recalc-item'; b.title = 'Перейти до клітинки';
    b.append(Object.assign(document.createElement('b'), { textContent: item.ref }), `${cut(item.before)} → ${cut(item.after)}`);
    b.onclick = async () => {
      const sep = item.ref.lastIndexOf('!'), sheet = item.ref.slice(0, sep), target = parseAddr(item.ref.slice(sep + 1));
      if (sheet !== state.sheet) await load(sheet);
      select(target.c, target.r);
    };
    p.appendChild(b);
  }
  if (r.changed > r.items.length) p.append(Object.assign(document.createElement('p'), { className: 'muted', textContent: `… і ще ${r.changed - r.items.length}` }));
}

async function showDiff(v, host) {
  host.querySelector('table.diff')?.remove();
  const data = await call('GET', '/api/diff', { a: v.id, b: 0 });
  if (!data) return;
  const t = document.createElement('table'); t.className = 'diff';
  if (!data.edits.length) { t.insertRow().insertCell().textContent = 'Поточний стан збігається з цією версією.'; }
  else for (const e of data.edits) {
    const r = t.insertRow();
    [`${e.sheet}!${e.a}`, e.before || '∅', '→', e.after || '∅'].forEach(text => { r.insertCell().textContent = text; });
  }
  host.appendChild(t);
}

async function restoreVersion(v) {
  if (!confirm(`Відновити версію «${v.name}»? Це одна операція в історії, її можна скасувати.`)) return;
  apply(await call('POST', '/api/restore', { id: v.id, sheet: state.sheet }), `Відновлено версію «${v.name}»`);
}

// Усі зміни проходять тут: оновлюємо стан, сітку й підсумок перерахунку.
function apply(next, okText) {
  if (!next) return;
  state = next; lastRecalc = next.recalc; render();
  say(okText || '', okText ? 'ok' : '');
}

async function load(sheet) {
  const next = await call('GET', '/api/state', sheet ? { sheet } : {});
  if (next) { state = next; render(); }
}

// ---- вибір клітинок і клавіатура

function select(c, r, extend = false) {
  sel = { c: Math.min(COLS, Math.max(1, c)), r: Math.min(ROWS, Math.max(1, r)) };
  if (!extend) anchor = { ...sel };
  say(''); markSelection();
}

let dragging = false;
$('grid').addEventListener('mousedown', e => {
  const td = e.target.closest('td'); if (!td || e.button !== 0) return;
  if (editor && td === editor.td) return;
  select(+td.dataset.c, +td.dataset.r, e.shiftKey); dragging = true;
});
$('grid').addEventListener('mouseover', e => {
  if (!dragging) return;
  const td = e.target.closest('td'); if (td) select(+td.dataset.c, +td.dataset.r, true);
});
document.addEventListener('mouseup', () => { dragging = false; });
$('grid').addEventListener('dblclick', e => { if (e.target.closest('td') && !editor) startEdit(null); });

$('bar').addEventListener('input', () => onEditorInput($('bar')));
$('bar').addEventListener('scroll', () => { $('barMirror').scrollLeft = $('bar').scrollLeft; });
$('bar').addEventListener('keydown', async e => {
  if (autocompleteKey(e)) return;
  if (e.key === 'Enter') { e.preventDefault(); if (await commit($('bar').value, sel.c, sel.r, 'bar')) { select(sel.c, sel.r + 1); $('bar').blur(); } }
  else if (e.key === 'Escape') { loadBar(); say(''); $('bar').blur(); }
});
$('bar').addEventListener('blur', () => { hideAutocomplete(); if (!editor) { clearRefColors(); showDependencies(); } });

document.addEventListener('keydown', async e => {
  if (e.target === $('bar') || (editor && e.target === editor.input) || e.target.closest('dialog')) return;
  const mod = e.ctrlKey || e.metaKey, key = e.key.toLowerCase();
  if (mod && key === 'z' && !e.shiftKey) { e.preventDefault(); $('undo').click(); return; }
  if (mod && (key === 'y' || (e.shiftKey && key === 'z'))) { e.preventDefault(); $('redo').click(); return; }
  if (e.target.tagName === 'BUTTON' || e.target.tagName === 'INPUT') return;
  if (mod && key === 'c') { e.preventDefault(); copySelection(); return; }
  if (mod && key === 'v') { e.preventDefault(); await pasteSelection(); return; }
  if (mod || e.altKey) return;
  const moves = { ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowLeft: [-1, 0], ArrowRight: [1, 0] };
  if (moves[e.key]) { e.preventDefault(); select(sel.c + moves[e.key][0], sel.r + moves[e.key][1], e.shiftKey); }
  else if (e.key === 'Delete' || e.key === 'Backspace') { e.preventDefault(); await clearSelection(); }
  else if (e.key === 'Enter' || e.key === 'F2') { e.preventDefault(); startEdit(null); }
  else if (e.key === 'Escape') { copied = null; paintCopied(); say(''); }
  else if (e.key.length === 1) { e.preventDefault(); startEdit(e.key); }
});

// ---- панель інструментів

$('undo').onclick = async () => { const what = state.undoLabel; apply(await call('POST', '/api/undo'), what ? 'Скасовано: ' + label(what) : ''); };
$('redo').onclick = async () => { const what = state.redoLabel; apply(await call('POST', '/api/redo'), what ? 'Повторено: ' + label(what) : ''); };
const structural = (op, axis) => async () => {
  const at = axis === 'row' ? sel.r : sel.c;
  apply(await call('POST', '/api/' + op, { sheet: state.sheet, axis, at }), (op === 'insert' ? 'Вставлено ' : 'Видалено ') + (axis === 'row' ? 'рядок ' + at : 'колонку ' + letters(at)));
};
$('addRow').onclick = structural('insert', 'row'); $('delRow').onclick = structural('delete', 'row');
$('addCol').onclick = structural('insert', 'col'); $('delCol').onclick = structural('delete', 'col');
$('fillDown').onclick = async () => {
  const to = prompt('Заповнити вниз до рядка (число):', String(Math.min(ROWS, sel.r + 5)));
  const last = parseInt(to, 10);
  if (!last || last <= sel.r) return;
  const a = letters(sel.c);
  apply(await call('POST', '/api/fill', { sheet: state.sheet, source: `${a}${sel.r}`, target: `${a}${sel.r + 1}:${a}${last}` }), `Заповнено ${a}${sel.r + 1}:${a}${last}`);
};
$('addSheet').onclick = async () => {
  const name = prompt('Назва нового аркуша:'); if (!name) return;
  apply(await call('POST', '/api/sheet', { name }), `Додано аркуш «${name}»`);
};
$('saveVersion').onclick = async () => {
  const name = prompt('Назва версії:', 'Версія ' + (state.versions.length + 1)); if (!name) return;
  apply(await call('POST', '/api/version', { name, sheet: state.sheet }), `Версію «${name}» збережено`);
  showTab('versions');
};
$('export').onclick = async () => {
  const blob = await call('GET', '/api/export'); if (!blob) return;
  const a = Object.assign(document.createElement('a'), { href: URL.createObjectURL(blob), download: 'workbook.json' });
  a.click(); URL.revokeObjectURL(a.href);
};
$('import').onclick = () => $('file').click();
$('file').onchange = async e => {
  const file = e.target.files[0]; if (!file) return;
  apply(await call('POST', '/api/import', {}, await file.text()), `Завантажено «${file.name}»`);
  e.target.value = '';
};

function showTab(which) {
  for (const [name, tab, panel] of [['history', 'tabHistory', 'panelHistory'], ['versions', 'tabVersions', 'panelVersions'], ['recalc', 'tabRecalc', 'panelRecalc']]) {
    $(tab).setAttribute('aria-selected', name === which); $(panel).hidden = name !== which;
  }
}
$('tabHistory').onclick = () => showTab('history');
$('tabVersions').onclick = () => showTab('versions');
$('tabRecalc').onclick = () => showTab('recalc');

// Допоміжні елементи: підказка до помилки й список функцій
document.body.append(
  Object.assign(document.createElement('div'), { id: 'tip', hidden: true }),
  Object.assign(document.createElement('div'), { id: 'ac', hidden: true, role: 'listbox' }));

$('bookName').textContent = BOOK;
buildGrid();
load();
