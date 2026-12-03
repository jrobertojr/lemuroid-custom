import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

// A bounded DOM double checks element identity and native/engine focus separately.
// Browser layout and physical D-pad behavior still require integration validation.
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const source = fs.readFileSync(path.join(root, 'lemuroid-app/src/main/assets/locadoura/js/views-tv.js'), 'utf8')
  .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '')
  .replace(/export /g, '');
const settings = { catalogVisibility: 'all' };
const downloaded = new Set();
const elements = new Map();
const frames = [];
let replacements = 0;
let engineFocus = null;
let observer = null;
let gridOverflow = 'auto';
const document = {
  activeElement: null,
  getElementById: (id) => elements.get(id) || null,
  createElement: (tag) => new Element(tag),
};
function matches(el, selector) {
  return selector.split(',').some((part) => {
    part = part.trim();
    if (part === '.tv-catalog-paging') return el.className === 'tv-catalog-paging';
    if (part === 'span') return el.tag === 'span';
    if (part === '.tv-rail-hint:last-child') return el.className === 'tv-rail-hint' && el.parent?.children.at(-1) === el;
    const match = part.match(/^\[data-([\w-]+)(?:="([^"]*)")?\]$/);
    if (!match) return false;
    const key = match[1].replace(/-([a-z])/g, (_, c) => c.toUpperCase());
    return el.dataset[key] !== undefined && (match[2] === undefined || el.dataset[key] === match[2]);
  });
}
class Element {
  constructor(tag = 'div') { this.tag = tag; this.dataset = {}; this.children = []; this.events = {}; this.scrollTop = 0; this.className = ''; this.html = ''; }
  get innerHTML() { return this.html; }
  set innerHTML(value) {
    if (this === grid) replacements++;
    for (const child of this.children) child.parent = null;
    this.children = []; this.html = value; this.parseCards(value);
  }
  parseCards(html, index = this.children.length) {
    const nodes = [...html.matchAll(/data-tv-game-idx="(\d+)"\s+data-tv-game-key="([^"]*)"/g)].map(([, idx, key]) => {
      const card = new Element('button');
      card.dataset = { tvGameIdx: idx, tvGameKey: key, focusable: 'true' };
      card.parent = this;
      return card;
    });
    this.children.splice(index, 0, ...nodes);
  }
  insertAdjacentHTML(position, html) {
    if (position === 'beforebegin') {
      this.parent.html += html;
      this.parent.parseCards(html, this.parent.children.indexOf(this));
    } else { this.html += html; this.parseCards(html); }
  }
  append(...nodes) { for (const el of nodes) { el.parent = this; this.children.push(el); } }
  insertBefore(el, reference) {
    if (this.contains(document.activeElement) && el.contains(document.activeElement)) document.activeElement = null;
    if (el.parent) el.remove();
    el.parent = this;
    const index = this.children.indexOf(reference);
    this.children.splice(index < 0 ? this.children.length : index, 0, el);
  }
  get classList() { return { toggle: (name, enabled) => {
    const names = new Set(this.className.split(' ').filter(Boolean));
    if (enabled) names.add(name); else names.delete(name);
    this.className = [...names].join(' ');
  } }; }
  focus() { document.activeElement = this; }
  querySelectorAll(selector) {
    return this.children.flatMap((child) => [...(matches(child, selector) ? [child] : []), ...child.querySelectorAll(selector)]);
  }
  prepend(el) { el.parent = this; this.children.unshift(el); }
  before(el) { if (el.id) elements.set(el.id, el); }
  remove() { if (this.parent) this.parent.children = this.parent.children.filter((el) => el !== this); this.parent = null; }
  removeAttribute(name) { if (name.startsWith('data-')) delete this.dataset[name.slice(5).replace(/-([a-z])/g, (_, c) => c.toUpperCase())]; }
  setAttribute() {}
  addEventListener(event, callback) { this.events[event] = callback; }
  contains(el) { return Boolean(el && (el === this || this.children.some((child) => child.contains(el)))); }
  querySelector(selector) { for (const child of this.children) { if (matches(child, selector)) return child; const found = child.querySelector(selector); if (found) return found; } return null; }
  closest(selector) { return matches(this, selector) ? this : this.parent?.closest(selector) || null; }
  blur() { if (document.activeElement === this) document.activeElement = null; }
}
const grid = new Element();
const stage = new Element();
const count = new Element();
elements.set('tv-game-grid', grid);
elements.set('tv-stage', stage);
elements.set('tv-shelf-count', count);
function focusElement(el) { engineFocus = el; document.activeElement = el; return el; }
const context = vm.createContext({
  console, document,
  getSettings: () => settings,
  updateSetting: (key, value) => { settings[key] = value; },
  getGameKey: (_, game) => game.title,
  getArtUrls: () => ({}), formatBytes: String,
  isFavorite: () => false,
  matchLocalRom: (_, game) => downloaded.has(game.title) ? { kind: 'exact' } : null,
  getButtonLabels: () => ({ prevTab: { svg: "L1" }, nextTab: { svg: "R1" } }), playConfirm() {}, playSwitch() {},
  getComputedStyle: () => ({ overflowY: gridOverflow, gridTemplateColumns: '150px 150px 150px' }),
  focusElement,
  focusFirst: () => focusElement(grid.children.find((el) => el.dataset.focusable)),
  refreshFocus() {
    if (!grid.contains(engineFocus)) focusElement(grid.children.find((el) => el.dataset.focusable));
  },
  setTimeout: () => 0, clearTimeout() {},
  requestAnimationFrame: (callback) => { frames.push(callback); },
  IntersectionObserver: class {
    constructor(callback, options) { this.callback = callback; this.options = options; observer = this; }
    observe(target) { this.target = target; } disconnect() {}
  },
});
const repositorySource = fs.readFileSync(path.join(root, 'lemuroid-app/src/main/assets/locadoura/js/repository-filter.js'), 'utf8').replace(/^export /gm, '');
Object.assign(context, vm.runInContext(`(function () { ${repositorySource}; return { getRepositoryFilter, setRepositoryFilter, getRepositoryOptions, matchesRepository, subscribeRepositoryFilter }; })()`, context));
vm.runInContext(source + '\nthis.api = { setTvData, appendBatch, renderTvGameGrid, initTvView, state: () => ({ filteredGames, windowStart, renderedCount, selectedHeroGame }) };', context);
const { api } = context;
api.initTvView();
const games = Array.from({ length: 600 }, (_, i) => ({ title: `Game ${i}`, rom: `rom${i}` }));
const cards = () => grid.children.filter((el) => el.dataset.tvGameIdx !== undefined);
const card = (index) => grid.querySelector(`[data-tv-game-idx="${index}"]`);
const flushFrames = () => { while (frames.length) frames.shift()(); };
api.setTvData({ consoleId: 'snes', games: games.slice(0, 100), loading: false });
assert.equal(cards().length, 24);
assert.equal(observer.options.root, grid);
assert.match(count.textContent, /1–24 de 100 títulos/);

// Native focus is deliberately independent of the engine until focusin synchronizes it.
const nativeCard = card(23);
document.activeElement = nativeCard;
grid.scrollTop = 123;
grid.events.focusin({ target: nativeCard });
assert.equal(engineFocus, nativeCard);
const beforeAppend = replacements;
flushFrames();
assert.equal(cards().length, 48);
assert.equal(replacements, beforeAppend);
assert.equal(card(23), nativeCard);
assert.equal(document.activeElement, nativeCard);
assert.equal(grid.scrollTop, 123);
assert.equal(api.state().selectedHeroGame, games[23]);

api.setTvData({ consoleId: 'snes', games, loading: false });
assert.equal(cards().length, 48);
assert.equal(replacements, beforeAppend);
assert.equal(card(23), nativeCard);
assert.equal(document.activeElement, nativeCard);
assert.equal(grid.scrollTop, 123);
// The final merged publication can contain the exact same objects and length.
api.setTvData({ consoleId: 'snes', games: [...games], loading: false });
assert.equal(replacements, beforeAppend);
assert.equal(card(23), nativeCard);
assert.equal(document.activeElement, nativeCard);
assert.equal(grid.scrollTop, 123);
for (let i = 0; i < 20; i++) api.appendBatch();
assert.equal(cards().length, 240);
assert.equal(api.state().renderedCount, 240);
assert.equal(grid.querySelector('[data-tv-page="next"]').textContent, 'Próximos títulos ▶');

// Refreshing the local library keeps the surviving key or the adjacent available game.
settings.catalogVisibility = 'available';
downloaded.add('Game 0');
api.renderTvGameGrid();
assert.equal(api.state().filteredGames.length, 599);
assert.equal(document.activeElement.dataset.tvGameKey, 'Game 23');
assert.equal(grid.scrollTop, 123);
downloaded.add('Game 23');
api.renderTvGameGrid();
assert.equal(api.state().filteredGames.length, 598);
assert.equal(document.activeElement.dataset.tvGameKey, 'Game 24');
settings.catalogVisibility = 'downloaded';
api.renderTvGameGrid();
assert.equal(cards().length, 2);
assert.equal(api.state().filteredGames.length, 2);
assert.equal(games.length, 600);

// A modal/header owns focus during background prefetch.
settings.catalogVisibility = 'all';
api.setTvData({ games, reset: true });
const outside = new Element('button');
document.activeElement = engineFocus = outside;
api.appendBatch();
assert.equal(document.activeElement, outside);
assert.equal(cards().length, 48);
gridOverflow = 'visible';
api.renderTvGameGrid();
assert.equal(observer.options.root, stage);
api.setTvData({ consoleId: 'nes', games, loading: false });
assert.equal(cards().length, 24);
assert.equal(api.state().windowStart, 0);
assert.equal(grid.scrollTop, 0);
// A focused rail card survives count updates and consoles arriving from a source.
const rail = new Element();
const railCard = (id) => {
  const button = new Element('button');
  button.className = 'tv-console-card'; button.dataset.tvConsoleId = id;
  button.append(new Element('span'), new Element('span'));
  return button;
};
const nes = railCard('nes');
const snes = railCard('snes');
const trailingHint = new Element(); trailingHint.className = 'tv-rail-hint';
rail.append(nes, snes, trailingHint);
rail.scrollLeft = 71;
elements.set('tv-console-rail', rail);
const consoles = [{ id: 'nes', name: 'NES', count: 7 }, { id: 'snes', name: 'SNES', count: 0, isRemoteOnly: true }];
document.activeElement = snes;
api.setTvData({ consoles, games });
assert.equal(rail.querySelector('[data-tv-console-id="snes"]'), snes);
assert.equal(snes.children[1].textContent, 'Online');
assert.equal(document.activeElement, snes);
assert.equal(rail.scrollLeft, 71);
api.setTvData({ consoles: [consoles[1], { id: 'gba', name: 'GBA', count: 15 }, consoles[0]], games });
assert.equal(rail.children[0], snes);
assert.equal(document.activeElement, snes);
assert.equal(rail.scrollLeft, 71);
assert.equal(rail.querySelector('[data-tv-console-id="gba"]').children[1].textContent, '15');
document.activeElement = outside;
api.setTvData({ consoles, games });
assert.equal(document.activeElement, outside);
assert.equal(rail.querySelector('[data-tv-console-id="nes"]'), nes);
assert.equal(rail.querySelector('[data-tv-console-id="gba"]'), null);
// Source changes preserve an existing game and intersect downloaded visibility.
const sourceGames = games.map((game, i) => ({ ...game, _sourceId: i % 2 ? 'cso' : 'psn', _sourceLabel: i % 2 ? 'PSP CSO' : 'PSP PSN' }));
api.setTvData({ consoleId: 'psp', games: sourceGames.slice(0, 100), loading: false, reset: true });
const retainedSourceCard = card(3);
document.activeElement = retainedSourceCard;
context.setRepositoryFilter('psp', 'cso');
assert.equal(api.state().filteredGames.length, 50);
assert.equal(document.activeElement.dataset.tvGameKey, 'Game 3');
assert.equal(cards().length, 24);
const preservedSourceCard = card(3);
const sourceReplacements = replacements;
api.setTvData({ consoleId: 'psp', games: sourceGames, loading: false });
assert.equal(api.state().filteredGames.length, 300);
assert.equal(card(3), preservedSourceCard);
assert.equal(replacements, sourceReplacements);
settings.catalogVisibility = 'downloaded';
api.renderTvGameGrid();
assert.equal(api.state().filteredGames.length, 1);
assert.equal(api.state().filteredGames[0].game.title, 'Game 23');
settings.catalogVisibility = 'all';
api.setTvData({ consoleId: 'snes', games });
assert.equal(api.state().filteredGames.length, 600);
api.setTvData({ consoleId: 'psp', games: sourceGames });
assert.equal(api.state().filteredGames.length, 300);
assert.match(elements.get('tv-repository-filter').innerHTML, /PSP CSO/);
console.log('TV catalog tests passed (24-card batches, DOM/focus/scroll/hero retention, progressive/final identity, rail identity/focus/counts, 240 cap, downloaded filters, neighbor focus, real observer roots, reset).');
