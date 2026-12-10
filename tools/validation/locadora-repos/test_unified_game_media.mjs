import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const base = new URL('../../../lemuroid-app/src/main/assets/locadoura/js/', import.meta.url);
const read = name => fs.readFileSync(new URL(name, base), 'utf8')
  .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '').replace(/^export\s+/gm, '');
const systems = [...read('sources.js').matchAll(/^\s*\{ id: "([^"]+)"/gm)].slice(0, 26).map(m => m[1]);
const plain = value => JSON.parse(JSON.stringify(value));
const deferred = () => { let resolve, reject; const promise = new Promise((r, j) => {resolve = r; reject = j;}); return {promise, resolve, reject}; };

function artHarness(window = {}) {
  const ctx = vm.createContext({window, URLSearchParams, getSystemMeta: () => null,
    isMameConsole: id => ['mame', 'fbneo', 'mame2003plus'].includes(id)});
  vm.runInContext(read('catalog.js') + ';this.api={getArtUrls,seed:(id,index)=>artCache.set(id,index)};', ctx);
  return ctx.api;
}

function metadataHarness(options = {}) {
  let now = 1000;
  let webCalls = 0;
  const plugin = options.plugin || {};
  const window = options.web ? {} : {__lemuroidNativeMedia: true, Capacitor: {Plugins: {LocadouraNative: plugin}}};
  const ctx = vm.createContext({window, console, Date: {now: () => now},
    setTimeout: options.setTimeout || setTimeout, clearTimeout,
    fetch: async () => { webCalls++; throw new Error('unexpected independent web query'); }});
  vm.runInContext(read('metadata-api.js') + ';this.api={fetchEnrichedMetadata,verifyLocalRomHash,normalizeRomHashes,cacheSize:()=>metadataLruCache.size};', ctx);
  return {...ctx.api, advance: ms => {now += ms;}, webCalls: () => webCalls, plugin};
}

test('all configured consoles get lazy native cover/snap/title URLs without a bundled art index', () => {
  assert.equal(systems.length, 26);
  const h = artHarness({__lemuroidNativeMedia: true});
  for (const system of systems) {
    const game = {title: 'Jogo & Tradução', file: 'Pasta/Jogo (Brasil) #1.chd'};
    const art = h.getArtUrls(system, game);
    for (const [field, kind] of [['boxUrl', 'cover'], ['snapUrl', 'snap'], ['titleUrl', 'title']]) {
      const url = new URL(art[field]);
      assert.equal(url.origin, 'https://locadoura.local');
      assert.equal(url.pathname, `/__game_media/${kind}`);
      assert.equal(url.searchParams.get('system'), system);
      assert.equal(url.searchParams.get('file'), game.file);
      assert.equal(url.searchParams.get('title'), game.title);
      assert.equal(url.searchParams.has('hint'), false);
    }
    assert.equal(art.boxFallbackUrl, null, 'native engine owns fallbacks and custom covers');
  }
});

test('native resolver receives typed direct/index hints while rejecting recursive local URLs', () => {
  const h = artHarness({LemuroidLocadoraNative: {}});
  const art = h.getArtUrls('fbneo', {rom: '1943', title: '1943', boxUrl: 'https://cdn.example/box.png',
    snapUrl: 'https://cdn.example/snap.png', titleUrl: 'https://locadoura.local/__game_media/title?system=fbneo'});
  assert.equal(new URL(art.boxUrl).searchParams.get('hint'), 'https://cdn.example/box.png');
  assert.equal(new URL(art.snapUrl).searchParams.get('hint'), 'https://cdn.example/snap.png');
  assert.equal(new URL(art.titleUrl).searchParams.has('hint'), false);
  assert.equal(new URL(art.boxUrl).searchParams.get('file'), '1943');
  h.seed('snes', {repo: 'Nintendo_SNES', entries: {'Chrono.zip': ['Chrono Cover', 'Chrono Snap', 'Chrono Title']}});
  const indexed = h.getArtUrls('snes', {file: 'Chrono.zip'});
  assert.match(new URL(indexed.boxUrl).searchParams.get('hint'), /Named_Boxarts\/Chrono%20Cover.png$/);
  assert.match(new URL(indexed.snapUrl).searchParams.get('hint'), /Named_Snaps\/Chrono%20Snap.png$/);
  assert.match(new URL(indexed.titleUrl).searchParams.get('hint'), /Named_Titles\/Chrono%20Title.png$/);
  assert.equal(h.getArtUrls('snes', {file: 'x', boxUrl: 'content://private-cover'}).boxUrl.includes('hint='), false);
});

test('standalone browser retains direct URLs and index fallback without fabricating native endpoints', () => {
  const h = artHarness();
  assert.equal(h.getArtUrls('psx', {file: 'missing.chd'}).boxUrl, null);
  assert.equal(h.getArtUrls('psx', {boxUrl: 'https://public.example/cover.png'}).boxUrl, 'https://public.example/cover.png');
  h.seed('psx', {repo: 'Sony_PlayStation', entries: {'Game.chd': 'Game'}});
  const art = h.getArtUrls('psx', {file: 'Game.chd'});
  assert.match(art.boxUrl, /thumbnails.libretro.com/);
  assert.match(art.boxFallbackUrl, /raw.githubusercontent.com/);
});

test('metadata delegates to one native pipeline and isolates same-title files, systems and hashes', async () => {
  const calls = [];
  const h = metadataHarness({plugin: {fetchGameMetadata: async request => {
    calls.push(plain(request)); return {ok: true, synopsis: 'Shared synopsis', synopsisSource: 'Wikipedia', synopsisLang: 'en',
      coverUrl: 'cover', snapUrl: 'snap', titleUrl: 'title', heroUrl: 'hero', hashMatch: {matched: false}};
  }}});
  const game = {title: 'Same', file: 'Same (USA).chd'};
  const result = await h.fetchEnrichedMetadata('psx', game, {crc32: 'DEADBEEF', sha1: 'not-real', md5: true});
  assert.deepEqual(calls[0].hash, {crc32: 'deadbeef'});
  assert.equal(result.coverUrl, 'cover'); assert.equal(result.snapUrl, 'snap'); assert.equal(result.titleUrl, 'title');
  assert.equal(result.hashMatch, false); assert.equal(result.synopsisLang, 'en');
  await h.fetchEnrichedMetadata('psx', game, {crc32: 'deadbeef'});
  assert.equal(calls.length, 1);
  await h.fetchEnrichedMetadata('psx', {...game, file: 'Same (Japan).chd'}, {crc32: 'deadbeef'});
  await h.fetchEnrichedMetadata('psp', game, {crc32: 'deadbeef'});
  await h.fetchEnrichedMetadata('psx', game, {crc32: 'ffffffff'});
  assert.equal(calls.length, 4); assert.equal(h.webCalls(), 0);
});

test('singleflight shares native work, successful cache expires and storage remains bounded', async () => {
  const pending = deferred(); let calls = 0;
  const h = metadataHarness({plugin: {fetchGameMetadata: async () => {calls++; return calls === 1 ? pending.promise : {ok: true};}}});
  const game = {title: 'One', file: 'One.zip'};
  const a = h.fetchEnrichedMetadata('nes', game), b = h.fetchEnrichedMetadata('nes', game);
  assert.equal(calls, 1); pending.resolve({ok: true, synopsis: 'One'});
  assert.equal((await a).synopsis, 'One'); assert.equal((await b).synopsis, 'One');
  h.advance(5 * 60 * 1000 + 1); await h.fetchEnrichedMetadata('nes', game); assert.equal(calls, 2);
  for (let i = 0; i < 80; i++) await h.fetchEnrichedMetadata('nes', {file: `${i}.zip`});
  assert.equal(h.cacheSize(), 60);
});

test('cancelled and timeout native requests never launch web fallbacks and remain retryable', async () => {
  let calls = 0;
  const h = metadataHarness({setTimeout: fn => setTimeout(fn, 10), plugin: {fetchGameMetadata: () => {
    calls++;
    if (calls === 1) return Promise.reject({code: 'Cancelled', message: 'Activity closed'});
    if (calls === 2) return new Promise(() => {});
    return Promise.resolve({ok: true, synopsis: 'Recovered'});
  }}});
  const game = {title: 'Retry', file: 'Retry.zip'};
  assert.equal((await h.fetchEnrichedMetadata('nes', game)).cancelled, true);
  assert.equal((await h.fetchEnrichedMetadata('nes', game)).timedOut, true);
  assert.equal((await h.fetchEnrichedMetadata('nes', game)).synopsis, 'Recovered');
  assert.equal(calls, 3); assert.equal(h.webCalls(), 0);
  const unavailable = metadataHarness();
  assert.equal((await unavailable.fetchEnrichedMetadata('nes', game)).ok, false);
  assert.equal(unavailable.webCalls(), 0);
});

test('negative metadata results expire promptly; catalog synopsis remains available in web preview', async () => {
  let calls = 0;
  const h = metadataHarness({plugin: {fetchGameMetadata: async () => {calls++; return {ok: false, error: 'Not found'};}}});
  const game = {file: 'Absent.zip'};
  await h.fetchEnrichedMetadata('nes', game); await h.fetchEnrichedMetadata('nes', game); assert.equal(calls, 1);
  h.advance(15_001); await h.fetchEnrichedMetadata('nes', game); assert.equal(calls, 2);
  const web = metadataHarness({web: true});
  assert.equal((await web.fetchEnrichedMetadata('nes', {synopsis: 'Existing'})).synopsis, 'Existing');
  assert.equal(web.webCalls(), 0);
});

test('hash verification sends validated objects and only explicit matched=true verifies a ROM', async () => {
  let match = {matched: false}; const calls = [];
  const h = metadataHarness({plugin: {
    hashLocalFile: async () => ({ok: true, size: 16, crc32: 'ABCDEF01', md5: 'F'.repeat(32), sha1: 'invalid'}),
    fetchGameMetadata: async request => {calls.push(plain(request)); return {ok: true, hashMatch: match};},
  }});
  const local = {docId: 'content://rom', treeUri: 'content://tree', localName: 'Game.zip'};
  assert.equal((await h.verifyLocalRomHash('nes', local)).hashMatch, false);
  assert.deepEqual(calls[0].hash, {crc32: 'abcdef01', md5: 'f'.repeat(32)});
  match = true; assert.equal((await h.verifyLocalRomHash('nes', local)).hashMatch, false);
  match = {matched: 'true'}; assert.equal((await h.verifyLocalRomHash('nes', local)).hashMatch, false);
  match = {matched: true}; assert.equal((await h.verifyLocalRomHash('nes', local)).hashMatch, true);
  assert.deepEqual(plain(h.normalizeRomHashes('DEADBEEF')), {});
});

function modalHarness() {
  const nodes = new Map();
  for (const id of ['game-modal', 'game-modal-title', 'game-modal-body', 'game-modal-metadata']) {
    const classes = new Set(); nodes.set(id, {innerHTML: '', textContent: '', dataset: {},
      classList: {add: value => classes.add(value), remove: value => classes.delete(value), contains: value => classes.has(value)},
      setAttribute() {}, removeAttribute() {}});
  }
  const pending = [];
  let focusChanges = 0;
  const ctx = vm.createContext({console, document: {readyState: 'loading', addEventListener() {}, getElementById: id => nodes.get(id) || null},
    window: {}, setStorageConsole() {}, getGameKey: (_, game) => game.file, isFavorite: () => false,
    getArtUrls: () => ({}), matchLocalRom: () => null,
    getSettings: () => ({folders: {games: '/roms'}}), formatBytes: String,
    focusFirst: () => {focusChanges++;}, refreshFocus() {}, renderTvGameGrid() {},
    fetchEnrichedMetadata: () => {const p = deferred(); pending.push(p); return p.promise;}});
  vm.runInContext(read('main.js') + ';currentEffectiveMode="tv";this.api={openGameModal,closeGameModal};', ctx);
  return {...ctx.api, pending, nodes, focusChanges: () => focusChanges};
}

test('closing and reopening the same game ignores old metadata success/failure and never moves focus on completion', async () => {
  const h = modalHarness(), game = {file: 'Same.zip', title: 'Same'};
  h.openGameModal('nes', game); h.closeGameModal(); h.openGameModal('nes', game);
  const focusAfterOpen = h.focusChanges();
  h.pending[0].resolve({ok: true, synopsis: 'STALE'}); await Promise.resolve(); await Promise.resolve();
  assert.equal(h.nodes.get('game-modal-metadata').innerHTML, '');
  h.pending[1].resolve({ok: true, synopsis: 'CURRENT'}); await Promise.resolve(); await Promise.resolve();
  assert.match(h.nodes.get('game-modal-metadata').innerHTML, /CURRENT/);
  assert.equal(h.focusChanges(), focusAfterOpen);
  h.openGameModal('nes', game); h.closeGameModal(); h.openGameModal('nes', game);
  h.pending[3].resolve({ok: true, synopsis: 'LATEST'}); await Promise.resolve(); await Promise.resolve();
  h.pending[2].reject(new Error('old failure')); await Promise.resolve(); await Promise.resolve(); await Promise.resolve();
  assert.match(h.nodes.get('game-modal-metadata').innerHTML, /LATEST/);
});


test('enriched gallery keeps provider covers, screenshots and titles without moving its selection', () => {
  const ctx = vm.createContext({console, document: {readyState: 'loading', addEventListener() {}}});
  vm.runInContext(read('main.js') + `;
    renderGameGalleryThumbs = () => {};
    syncGameGalleryStage = () => {};
    activeModalPhotos = [{url: 'original', label: 'Capa'}];
    activeModalPhotoIndex = 0;
    appendEnrichedPhotos({coverUrl: 'cover', snapUrl: 'snap', titleUrl: 'title', heroUrl: 'hero'});
    appendEnrichedPhotos({snapUrl: 'snap'});
    this.result = {photos: activeModalPhotos, index: activeModalPhotoIndex};`, ctx);
  assert.deepEqual(plain(ctx.result.photos.map(p => p.url)), ['original', 'cover', 'snap', 'title', 'hero']);
  assert.equal(ctx.result.index, 0);
});


test('library URI reaches shared metadata without requiring a separate local match', async () => {
  const calls = [];
  const h = metadataHarness({plugin: {fetchGameMetadata: async args => {calls.push(plain(args)); return {ok: true};}}});
  await h.fetchEnrichedMetadata('fbneo', {file: '1941.zip', docUri: 'content://roms/one', treeUri: 'content://tree'});
  await h.fetchEnrichedMetadata('fbneo', {file: '1941.zip', docUri: 'content://roms/two', treeUri: 'content://tree'});
  assert.equal(calls.length, 2);
  assert.equal(calls[0].docUri, 'content://roms/one');
  assert.equal(calls[1].docUri, 'content://roms/two');
  assert.equal(calls[0].treeUri, 'content://tree');
});


test('native gallery updates equivalent image endpoints without duplicating photos or changing selection', () => {
  const ctx = vm.createContext({console, URL, document: {readyState: 'loading', addEventListener() {}}});
  vm.runInContext(read('main.js') + `;
    renderGameGalleryThumbs = () => {};
    syncGameGalleryStage = () => {};
    activeModalPhotos = [{url: 'https://locadoura.local/__game_media/cover?system=nes&file=Game.zip&title=Game', label: 'Capa'}];
    activeModalPhotoIndex = 0;
    appendEnrichedPhotos({coverUrl: 'https://locadoura.local/__game_media/cover?system=nes&title=Game&file=Game.zip&hint=https%3A%2F%2Fexample.org%2Fcover.png&docUri='});
    this.result = {photos: activeModalPhotos, index: activeModalPhotoIndex};`, ctx);
  assert.equal(ctx.result.photos.length, 1);
  assert.equal(new URL(ctx.result.photos[0].url).searchParams.has('hint'), false);
  assert.match(ctx.result.photos[0].fallbackUrl, /hint=/);
  assert.equal(ctx.result.index, 0);
});


test('late errors from rebuilt gallery thumbnails cannot delete another photo', () => {
  const elements = new Map();
  const ctx = vm.createContext({console, document: {readyState: 'loading', addEventListener() {},
    getElementById: id => elements.get(id) || null}});
  vm.runInContext(read('main.js') + `;
    syncGameGalleryStage = () => {};
    activeModalPhotos = [{url:'cover',label:'Capa'}, {url:'snap',label:'Jogo'}, {url:'title',label:'Título'}];
    activeModalPhotoIndex=1;
    this.api={renderGameGalleryThumbs,removeBrokenGamePhoto, photos:()=>activeModalPhotos,index:()=>activeModalPhotoIndex};`, ctx);
  const images = [];
  const wrap = {innerHTML:'', contains: img => img.attached,
    querySelectorAll: () => images};
  function image(idx) {
    const handlers={};
    const img={attached:true,dataset:{}, src:['cover','snap','title'][idx],
      closest:()=>({dataset:{photoIdx:String(idx)}}),
      addEventListener:(name,callback)=>{handlers[name]=callback;},
      getAttribute:()=>img.src, removeAttribute(){}, handlers};
    return img;
  }
  images.push(image(0),image(1),image(2));
  elements.set('game-gallery-thumbs',wrap);
  ctx.api.renderGameGalleryThumbs();
  const old=images[0]; old.attached=false;
  ctx.api.removeBrokenGamePhoto(0);
  assert.equal(ctx.api.index(),0,'selected screenshot remains selected after earlier cover fails');
  old.handlers.error();
  assert.deepEqual(plain(ctx.api.photos().map(photo=>photo.url)),['snap','title']);
});

test('metadata alternatives do not replace an already working cover or reset selection', () => {
  const ctx = vm.createContext({console, URL, document:{readyState:'loading',addEventListener(){}}});
  vm.runInContext(read('main.js') + `;
    renderGameGalleryThumbs=()=>{}; syncGameGalleryStage=()=>{};
    activeModalPhotos=[{url:'https://locadoura.local/__game_media/cover?system=psp&file=Game.cso&full=1',label:'Capa',loadedUrl:'working'}];
    activeModalPhotoIndex=0;
    appendEnrichedPhotos({coverUrl:'https://locadoura.local/__game_media/cover?system=psp&file=Game.cso&hint=alternative'});
    this.result={photos:activeModalPhotos,index:activeModalPhotoIndex};`,ctx);
  assert.equal(ctx.result.photos.length,1);
  assert.match(ctx.result.photos[0].url,/full=1/);
  assert.match(ctx.result.photos[0].fallbackUrl,/alternative/);
  assert.equal(ctx.result.index,0);
});


function stageHarness(photos) {
  const nodes = new Map();
  const classes = () => ({toggle(){},add(){},remove(){},contains:()=>false});
  function image() {
    const handlers = {};
    return {src:'',dataset:{},classList:classes(),handlers,
      getAttribute(name){return name==='src'?this.src:null;},
      removeAttribute(name){if(name==='src')this.src='';},
      cloneNode:()=>image(), replaceWith(next){nodes.set('game-gallery-main-img',next);},
      addEventListener(name,callback){handlers[name]=callback;}};
  }
  nodes.set('game-gallery-main-img',image());
  nodes.set('game-gallery-stage',{dataset:{}});
  nodes.set('game-gallery-caption',{textContent:''});
  nodes.set('game-gallery-placeholder',{classList:classes()});
  const ctx=vm.createContext({console,document:{readyState:'loading',addEventListener(){},getElementById:id=>nodes.get(id)||null}});
  vm.runInContext(read('main.js') + `;
    activeGameModal={};
    this.api={syncGameGalleryStage,selectGamePhoto,setPhotos:photos=>{activeModalPhotos=photos;activeModalPhotoIndex=0;},photos:()=>activeModalPhotos};`,ctx);
  ctx.api.setPhotos(photos);
  return {...ctx.api,nodes,main:()=>nodes.get('game-gallery-main-img')};
}

test('stage failure recovers independently of a successful or lazy thumbnail and ignores old requests',()=>{
  const cover={url:'cover',fallbackUrl:'mirror',label:'Capa',loadedUrl:'cover'};
  const h=stageHarness([cover,{url:'snap',label:'Jogo'}]);
  h.syncGameGalleryStage();
  const old=h.main();
  old.handlers.error();
  assert.equal(h.main().src,'mirror','stage owns fallback without waiting for a thumbnail error');
  assert.equal(h.photos().length,2,'a successful thumbnail photo remains in the gallery');
  h.main().handlers.load();
  old.handlers.error();
  assert.equal(h.main().src,'mirror','late error cannot alter the new request');
  h.selectGamePhoto(1);
  const selected=h.main();
  old.handlers.load(); old.handlers.error();
  assert.equal(h.main(),selected);
  assert.equal(h.main().src,'snap');
});

test('a lazy or absent thumbnail cannot leave the stage broken or cause infinite retries',()=>{
  const photo={url:'remote',label:'Capa'};
  const h=stageHarness([photo]);
  h.syncGameGalleryStage();
  const first=h.main(); first.handlers.error();
  assert.notEqual(h.main(),first,'one retry creates a separate attributable request');
  const retry=h.main(); retry.handlers.error();
  assert.equal(h.main(),retry,'failure is bounded to one retry per URL');
  assert.equal(h.photos().length,1,'stage failure does not delete the photo by global selection');
  assert.equal(h.nodes.get('game-gallery-stage').dataset.hasPhoto,'false');
  assert.match(h.nodes.get('game-gallery-caption').textContent,/indisponível/);
  photo.fallbackUrl='later-enrichment'; h.syncGameGalleryStage();
  assert.equal(h.main().src,'later-enrichment','late metadata can recover an unavailable image');
  const late=h.main();
  h.setPhotos([{url:'another-modal',label:'Jogo'}]);h.syncGameGalleryStage();
  late.handlers.error();
  assert.equal(h.main().src,'another-modal');
  assert.equal(h.photos().length,1);
});
