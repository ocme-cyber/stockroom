'use strict';
const el = id => document.getElementById(id);
const message = (text, error = false) => {
  el('status').textContent = text;
  el('status').className = error ? 'error' : '';
};
async function api(path, method = 'GET', data, headers = {}) {
  const response = await fetch('/api' + path, {
    method, headers: {'Content-Type': 'application/json', ...headers}, body: JSON.stringify(data)
  });
  if (response.status === 204) return;
  const result = await response.json();
  if (!response.ok) throw Error(result.detail || result.title || String(response.status));
  return result;
}
function action(id, event, handler) {
  el(id).addEventListener(event, async e => {
    e.preventDefault();
    const btn = e.submitter || (event === 'click' ? e.currentTarget : null);
    if (btn) btn.disabled = true;
    message('');
    try { await handler(); } catch (err) { message(err.message, true); }
    finally { if (btn) btn.disabled = false; }
  });
}
function options(id, values, label) {
  const input = el(id), old = input.value;
  input.replaceChildren(...values.map(x => new Option(label(x), x.id)));
  if (values.some(x => String(x.id) === old)) input.value = old;
}
function rows(id, values, render, empty) {
  const list = el(id);
  list.replaceChildren();
  if (!values.length) list.textContent = empty;
  for (const value of values) {
    const [left, right, handler] = render(value);
    const row = document.createElement('div');
    row.className = 'row';
    const text = document.createElement('span');
    text.textContent = left;
    const extra = document.createElement(handler ? 'button' : 'strong');
    extra.textContent = right;
    if (handler) {
      extra.className = 'alt';
      extra.onclick = async () => {
        extra.disabled = true;
        try { await handler(); } catch (err) { message(err.message, true); }
        finally { extra.disabled = false; }
      };
    }
    row.append(text, extra);
    list.append(row);
  }
}
let low = false, products = [], pending;
function render() {
  const shown = products.filter(x => !low || x.quantity < x.minimum);
  rows('catalog',shown,x => [x.name+' · '+x.sku+'\nМинимум '+x.minimum,
    x.quantity+' шт.'+(x.quantity < x.minimum ? ' · пополнить' : '')],
    low ? 'Нет товаров ниже минимума.' : 'Сначала создайте карточку товара.');
}
async function historyForItem() {
  const id = el('item').value;
  const data = id ? await api('/products/'+id+'/movements') : [];
  if (el('item').value !== id) return;
  rows('history',data,x => [x.note+'\n'+new Date(x.createdAt).toLocaleString('ru-RU'),
    (x.delta>0?'+':'')+x.delta+' → '+x.balance+' шт.'],'Операций пока нет.');
}
async function refresh(id) {
  products = await api('/products');
  options('item',products,x => x.sku+' · '+x.name);
  if (id) el('item').value = id;
  render();
  await historyForItem();
}
action('item','change',historyForItem);
action('filter','click',async () => {
  low = !low;
  el('filter').textContent = low ? 'Все товары' : 'Только ниже минимума';
  await refresh();
});
action('new','submit',async () => {
  const x = await api('/products','POST',{sku:el('sku').value,name:el('name').value,minimum:+el('minimum').value});
  el('new').reset();
  await refresh(x.id);
  message('Карточка создана.');
});
action('movement','submit',async () => {
  const path = '/products/'+el('item').value+'/movements';
  const body = {delta:el('direction').value*el('units').value,note:el('note').value};
  const signature = path+JSON.stringify(body);
  if (pending?.signature !== signature) pending = {signature,key:crypto.randomUUID()};
  await api(path,'POST',body,{'Idempotency-Key':pending.key});
  pending = null;
  el('note').value = '';
  await refresh();
  message('Операция записана.');
});
refresh().catch(err => message(err.message, true));
