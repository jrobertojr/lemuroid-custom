import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../../../lemuroid-app/src/main/assets/locadoura/js/main.js', import.meta.url), 'utf8')
  .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '').replace(/export /g, '');

function harness() {
  const events = [], nodes = new Map();
  for (const id of ['utility-modal', 'utility-modal-body', 'utility-modal-title', 'utility-modal-close', 'utility-library-results', 'utility-library-search']) {
    const classes = new Set(id === 'utility-modal' ? ['hidden'] : []);
    nodes.set(id, { id, innerHTML: '', textContent: '', value: '', listeners: {}, click() { events.push('input-click'); },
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
    focusFirst() { events.push('first'); }, refreshFocus() { events.push('restore'); }, focusElement(el) { doc.activeElement = el; events.push('focus-search'); },
    isSidebarOpen: () => false, openSidebar() { events.push('sidebar'); }, closeSidebar() {},
    playSwitch() {}, playConfirm() {}, playBack() {},
  });
  vm.runInContext(source + `;currentEffectiveMode='tv';this.api={open:openUtilityModal,close:closeUtilityModal,dispatch:handleInputAction,bind:bindModalEvents,select(id){currentConsoleId=id;},page(){return libraryPage;},rows(){return tvLibraryCache;}};`, ctx);
  ctx.api.bind();
  return { api: ctx.api, events, doc, settings,
    rows: nodes.get('utility-library-results'), input: nodes.get('utility-library-search'),
    search(value) { const input=nodes.get('utility-library-search'); input.value=value; doc.activeElement=input; nodes.get('utility-modal-body').listeners.input({target:input}); },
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
  assert.match(h.rows.innerHTML, /data-focus-default="true"[^>]+data-util-lib-idx="0"/);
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

const entry = (consoleId, title, localName=title, docId=title) => ({consoleId, consoleName:consoleId, game:{title, file:localName}, match:{docId, localName}});

test('Library shows only the selected console including after reopening for another system', async () => {
  const h=harness();
  h.setLoader(async()=>({items:[entry('snes','SNES game'),entry('psx','PS1 game'),entry('local','Unknown')]}));
  await h.api.open('library');
  assert.match(h.title.textContent,/snes/);assert.equal(h.api.rows().length,1);
  assert.match(h.rows.innerHTML,/SNES game/);assert.doesNotMatch(h.rows.innerHTML,/PS1 game|Unknown/);
  h.api.close();h.api.select('psx');await h.api.open('library');
  assert.match(h.title.textContent,/psx/);assert.match(h.rows.innerHTML,/PS1 game/);assert.doesNotMatch(h.rows.innerHTML,/SNES game/);
});

test('Search matches title and filename without accents, case or remote calls; input stays mounted', async () => {
  const h=harness();let calls=0;
  h.setLoader(async()=>{calls++;return {items:[entry('snes','Ação Retrô','Other.sfc'),entry('snes','Mario','mario_world.sfc'),entry('psx','Ação PS1')]};});
  await h.api.open('library');const controls=h.body.innerHTML,input=h.input;
  h.search('ACAO');assert.equal(h.api.rows().length,1);assert.match(h.rows.innerHTML,/Ação Retrô/);
  h.search('WORLD.SFC');assert.equal(h.api.rows()[0].game.title,'Mario');
  h.search('absent');assert.match(h.rows.innerHTML,/Nenhum jogo corresponde/);
  assert.equal(calls,1);assert.equal(h.body.innerHTML,controls);assert.equal(h.doc.activeElement,input);
  await h.action('clear-library-search');assert.equal(h.api.rows().length,2);assert.equal(h.input.value,'');
});

test('Search resets pagination and keeps detail/delete indices aligned with filtered documents', async () => {
  const h=harness();h.setLoader(async()=>({items:Array.from({length:55},(_,i)=>entry('snes',`Game ${i}`,`Game${i}.sfc`,`doc:${i}`))}));
  await h.api.open('library');await h.action('library-next');assert.equal(h.api.page(),1);
  h.search('Game 54');assert.equal(h.api.page(),0);assert.equal(h.api.rows()[0].match.docId,'doc:54');
  assert.match(h.rows.innerHTML,/data-util-lib-idx="0"/);assert.match(h.rows.innerHTML,/data-util-delete-idx="0"/);
  await h.api.open('library',{keepPage:true});assert.equal(h.api.rows().length,1);assert.equal(h.api.rows()[0].match.docId,'doc:54');
});

test('Search shortcut in Library targets its own input instead of opening catalog search', async () => {
  const h=harness();await h.api.open('library');h.events.length=0;h.api.dispatch('search');
  assert.deepEqual(h.events,['focus-search','input-click']);assert.equal(h.doc.activeElement,h.input);
});

test('Late response from a previous console cannot leak games into a new console library', async () => {
  const h=harness();let resolve;
  h.setLoader(()=>new Promise(r=>{resolve=r;}));const old=h.api.open('library');
  h.api.select('psx');h.setLoader(async()=>({items:[entry('psx','New PS1')]}));await h.api.open('library');
  resolve({items:[entry('snes','Stale SNES')]});await old;
  assert.match(h.rows.innerHTML,/New PS1/);assert.doesNotMatch(h.rows.innerHTML,/Stale SNES/);
});
