import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const source = fs.readFileSync(path.join(root, 'lemuroid-app/src/main/assets/locadoura/js/views-mobile.js'), 'utf8')
  .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '')
  .replace(/export /g, '');
let settings = { catalogVisibility: 'all', showInlineArt: true };
const downloaded = new Set();
let matches = 0;
let replacements = 0;
const scroll = { scrollTop: 100, scrollTo({ top }) { this.scrollTop = top; } };
const list = {
  dataset: {}, html: '',
  set innerHTML(value) { this.html = value; replacements++; },
  get innerHTML() { return this.html; },
  insertAdjacentHTML(_, html) { this.html += html; },
  querySelector(selector) {
    if (selector === '[data-game-idx]') return this.html.includes('data-game-idx=') ? {} : null;
    if (selector === '[data-mobile-more]') return this.html.includes('data-mobile-more') ? {} : null;
    if (selector === '[data-mobile-catalog-footer]') return this.html.includes('data-mobile-catalog-footer')
      ? { remove: () => { this.html = this.html.replace(/<div class="mobile-catalog-footer"[\s\S]*$/, ''); } } : null;
    return null;
  },
};
const resultCount = {};
let lastObserver;
const context = vm.createContext({
  console, Map, Set,
  document: { getElementById(id) { return ({ 'mobile-game-list': list, 'mobile-content-scroll': scroll, 'mobile-result-count': resultCount })[id] || null; } },
  getSettings: () => settings,
  updateSetting: (key, value) => { settings[key] = value; },
  getGameKey: (_, game) => game.title,
  isFavorite: () => false,
  matchLocalRom: (_, game) => { matches++; return downloaded.has(game.title) ? { kind: 'exact', localName: game.title } : null; },
  getArtUrls: () => ({}), formatBytes: String,
  IntersectionObserver: class {
    constructor(callback, options) { this.callback = callback; this.options = options; lastObserver = this; }
    observe() {} disconnect() { this.disconnected = true; }
  },
});
const repositorySource = fs.readFileSync(path.join(root, 'lemuroid-app/src/main/assets/locadoura/js/repository-filter.js'), 'utf8').replace(/^export /gm, '');
Object.assign(context, vm.runInContext(`(function () { ${repositorySource}; return { getRepositoryFilter, setRepositoryFilter, getRepositoryOptions, matchesRepository, subscribeRepositoryFilter }; })()`, context));
vm.runInContext(source + '\nthis.api = { setMobileData, refreshMobileCatalog, appendCatalogBatch, applyFiltersAndRender, getState: () => ({filteredGames, windowStart, visibleCount, renderedCatalogGames}) };', context);
const { api } = context;
const games = Array.from({length: 600}, (_, i) => ({title: `Game ${i}`, rom: `rom${i}`}));
const count = () => (list.html.match(/data-game-idx=/g) || []).length;
api.setMobileData({ consoleId: 'snes', games: games.slice(0, 100), loading: false });
assert.equal(count(), 24);
assert.equal(lastObserver.options.root, scroll);
assert.equal(matches, 24); // all visibility matches only materialized cards
const beforeAppend = replacements;
api.appendCatalogBatch();
assert.equal(count(), 48);
assert.equal(replacements, beforeAppend);
assert.equal(scroll.scrollTop, 100);
api.setMobileData({ consoleId: 'snes', games, loading: false });
assert.equal(count(), 48);
assert.equal(replacements, beforeAppend);
assert.equal(scroll.scrollTop, 100);
for (let i=0; i<20; i++) api.appendCatalogBatch();
assert.equal(count(), 240);
assert.match(list.html, /data-mobile-window="next"/);
assert.doesNotMatch(list.html, /data-mobile-more/);
settings.catalogVisibility = 'available';
downloaded.add('Game 0');
api.refreshMobileCatalog();
assert.equal(count(), 24);
assert.equal(api.getState().filteredGames.length, 599);
assert.doesNotMatch(list.html, />Game 0</);
assert.equal(games.length, 600);
downloaded.add('Game 1');
api.refreshMobileCatalog();
assert.equal(api.getState().filteredGames.length, 598);
settings.catalogVisibility = 'downloaded';
api.refreshMobileCatalog();
assert.equal(count(), 2);
assert.equal(api.getState().filteredGames.length, 2);
settings.catalogVisibility = 'all';
api.refreshMobileCatalog();
api.appendCatalogBatch();
api.setMobileData({ games, reset: true });
assert.equal(count(), 24);
assert.equal(scroll.scrollTop, 0);
api.appendCatalogBatch();
api.setMobileData({ consoleId: 'nes', games });
assert.equal(count(), 24);
assert.equal(api.getState().visibleCount, 24);
assert.match(source, /loading="lazy"/);
// The shared source selection intersects existing filters and survives console changes.
const sourceGames = games.map((game, i) => ({ ...game, _sourceId: i % 2 ? 'cso' : 'psn' }));
context.setRepositoryFilter('psp', 'cso');
api.setMobileData({ consoleId: 'psp', games: sourceGames.slice(0, 100), reset: true });
assert.equal(api.getState().filteredGames.length, 50);
api.appendCatalogBatch();
const sourceReplacements = replacements;
api.setMobileData({ consoleId: 'psp', games: sourceGames });
assert.equal(api.getState().filteredGames.length, 300);
assert.equal(replacements, sourceReplacements);
assert.equal(count(), 48);
settings.catalogVisibility = 'downloaded';
api.refreshMobileCatalog();
assert.equal(api.getState().filteredGames.length, 1);
assert.equal(api.getState().filteredGames[0].title, 'Game 1');
settings.catalogVisibility = 'all';
api.setMobileData({ consoleId: 'snes', games });
assert.equal(api.getState().filteredGames.length, 600);
api.setMobileData({ consoleId: 'psp', games: sourceGames });
assert.equal(api.getState().filteredGames.length, 300);
console.log('Mobile catalog batching/filter tests passed (initial, append, progressive data, cap, visibility, sync, reset, console).');
