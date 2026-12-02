import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../../../lemuroid-app/src/main/assets/locadoura/js/main.js', import.meta.url), 'utf8')
  .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '').replace(/export /g, '');

function harness() {
  const events = [], nodes = new Map();
  for (const id of ['utility-modal', 'utility-modal-body', 'utility-modal-title', 'utility-modal-close']) {
    const classes = new Set(id === 'utility-modal' ? ['hidden'] : []);
    nodes.set(id, { id, innerHTML: '', textContent: '', listeners: {},
      classList: { contains: x => classes.has(x), add: x => classes.add(x), remove: x => classes.delete(x) },
      addEventListener(type, fn) { this.listeners[type] = fn; },
    });
  }
  const doc = { readyState: 'loading', activeElement: {}, addEventListener() {}, getElementById: id => nodes.get(id) || null };
  let loadLibrary = async () => ({ items: [{ consoleId: 'snes', game: { title: 'Local game' }, match: { docId: 'safe-demo', localName: 'Demo.sfc' } }] });
  const settings = { catalogVisibility: 'all' };
  const ctx = vm.createContext({ document: doc, window: {}, console,
    getUnifiedLibrary: (...args) => loadLibrary(...args), loadConsoleGames() {}, loadConsoleArt() {},
    getDownloadQueue: () => [], getSettings: () => settings, updateSetting(k, v) { settings[k] = v; },
    focusFirst() { events.push('first'); }, refreshFocus() { events.push('restore'); },
    isSidebarOpen: () => false, openSidebar() { events.push('sidebar'); }, closeSidebar() {},
    playSwitch() {}, playConfirm() {}, playBack() {},
  });
  vm.runInContext(source + `;currentEffectiveMode='tv';this.api={open:openUtilityModal,close:closeUtilityModal,dispatch:handleInputAction,bind:bindModalEvents};`, ctx);
  ctx.api.bind();
  return { api: ctx.api, events, doc, settings,
    body: nodes.get('utility-modal-body'), title: nodes.get('utility-modal-title'), modal: nodes.get('utility-modal'),
    setLoader(fn) { loadLibrary = fn; },
    action(name) { return nodes.get('utility-modal-body').listeners.click({ target: { closest(selector) { return selector === '[data-util-action]' ? { dataset: { utilAction: name } } : null; } } }); },
  };
}

test('TV Menu contains the three secondary actions and confines the filter shortcut', async () => {
  const h = harness(); h.api.dispatch('menu');
  assert.equal(h.title.textContent, 'Menu da Locadora');
  for (const action of ['open-library', 'open-downloads', 'open-settings']) assert.match(h.body.innerHTML, new RegExp(action));
  h.api.dispatch('toggleDownloaded'); assert.equal(h.settings.catalogVisibility, 'all');
  assert.equal(h.events.at(-1), 'first');
});

test('Menu to Library starts with default details instead of an old spatial neighbor', async () => {
  const h = harness(); await h.api.open('menu'); h.events.length = 0;
  await h.action('open-library');
  assert.match(h.title.textContent, /Minha Biblioteca/);
  assert.match(h.body.innerHTML, /data-focus-default="true"[^>]+data-util-lib-idx="0"/);
  assert.deepEqual(h.events, ['first']);
});

test('a pending Library response cannot replace a newer Menu', async () => {
  const h = harness(); let resolve;
  h.setLoader(() => new Promise(r => { resolve = r; }));
  const pending = h.api.open('library'); await h.api.open('menu');
  const menu = h.body.innerHTML; resolve({ items: [] }); await pending;
  assert.equal(h.body.innerHTML, menu); assert.equal(h.title.textContent, 'Menu da Locadora');
});

test('closing during Library lookup keeps the late response hidden', async () => {
  const h = harness(); let resolve;
  h.setLoader(() => new Promise(r => { resolve = r; }));
  const pending = h.api.open('library'); h.api.close();
  resolve({ items: [] }); await pending;
  assert.equal(h.modal.classList.contains('hidden'), true);
  assert.match(h.body.innerHTML, /Sincronizando/);
});

test('Settings restores the catalogue origin before opening the sidebar', async () => {
  const h = harness(); await h.api.open('menu'); h.events.length = 0;
  await h.action('open-settings');
  assert.equal(h.modal.classList.contains('hidden'), true);
  assert.deepEqual(h.events, ['restore', 'sidebar']);
});

test('Menu to Downloads replaces the utility page and Back closes that layer', async () => {
  const h = harness(); await h.api.open('menu'); h.events.length = 0;
  await h.action('open-downloads'); assert.match(h.title.textContent, /Downloads/);
  assert.equal(h.events.at(-1), 'first');
  h.api.dispatch('back'); assert.equal(h.modal.classList.contains('hidden'), true);
  assert.equal(h.events.at(-1), 'restore');
});
