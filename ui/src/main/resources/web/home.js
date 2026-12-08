'use strict';

const $ = id => document.getElementById(id);

function say(text, kind = '') { const m = $('message'); m.textContent = text || ''; m.className = kind; }

async function call(method, path, params = {}, body) {
  const res = await fetch(path + '?' + new URLSearchParams(params), { method, body });
  const data = await res.json();
  if (!res.ok) { say(data.error || res.statusText, 'error'); return null; }
  return data;
}

function card(book) {
  const div = document.createElement('div'); div.className = 'card';
  const open = document.createElement('a'); open.className = 'open'; open.textContent = book.name;
  open.href = '/book.html?name=' + encodeURIComponent(book.name);
  div.appendChild(open);
  if (book.error) {
    div.append(Object.assign(document.createElement('div'), { className: 'broken', textContent: book.error }));
  } else {
    const stats = document.createElement('div'); stats.className = 'stats';
    for (const text of [`аркушів: ${book.sheets}`, `клітинок: ${book.cells}`, `формул: ${book.formulas}`, `версій: ${book.versions}`]) {
      stats.append(Object.assign(document.createElement('span'), { textContent: text }));
    }
    div.appendChild(stats);
  }
  div.append(Object.assign(document.createElement('div'), { className: 'when', textContent: 'Змінено: ' + new Date(book.modified).toLocaleString('uk-UA') }));
  const actions = document.createElement('div'); actions.className = 'actions';
  const rename = Object.assign(document.createElement('button'), { textContent: 'Перейменувати' });
  rename.onclick = async () => {
    const to = prompt('Нова назва книги:', book.name); if (!to || to === book.name) return;
    show(await call('POST', '/api/books/rename', { from: book.name, to }), `Книгу перейменовано на «${to}»`);
  };
  const remove = Object.assign(document.createElement('button'), { textContent: 'Видалити' });
  remove.onclick = async () => {
    if (!confirm(`Видалити книгу «${book.name}»? Файл буде переміщено в папку workbooks/.trash, його можна повернути вручну.`)) return;
    show(await call('POST', '/api/books/delete', { name: book.name }), `Книгу «${book.name}» видалено`);
  };
  actions.append(rename, remove); div.appendChild(actions);
  return div;
}

function show(data, okText) {
  if (!data) return;
  const cards = $('cards'); cards.textContent = '';
  if (!data.books.length) cards.append(Object.assign(document.createElement('p'), { className: 'muted', textContent: 'Книг ще немає. Створіть першу вище.' }));
  data.books.forEach(book => cards.appendChild(card(book)));
  say(okText || '', okText ? 'ok' : '');
}

$('createForm').addEventListener('submit', async e => {
  e.preventDefault();
  const name = $('newName').value.trim();
  if (!name) { say('Введіть назву книги.', 'error'); return; }
  const data = await call('POST', '/api/books', { name, kind: $('newKind').value });
  if (data) { $('newName').value = ''; location.href = '/book.html?name=' + encodeURIComponent(name); }
});

$('importBook').onclick = () => $('importFile').click();
$('importFile').onchange = async e => {
  const file = e.target.files[0]; if (!file) return;
  const name = (prompt('Назва книги:', file.name.replace(/\.json$/i, '')) || '').trim();
  if (name) show(await call('POST', '/api/books/import', { name }, await file.text()), `Книгу «${name}» завантажено`);
  e.target.value = '';
};

call('GET', '/api/books').then(data => show(data));
