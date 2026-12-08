import assert from 'node:assert/strict';
import test from 'node:test';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const assetsDir = path.join(root, 'lemuroid-app/src/main/assets/locadoura');

function readJs(name) {
  return fs
    .readFileSync(path.join(assetsDir, 'js', name), 'utf8')
    .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '')
    .replace(/^export\s+/gm, '');
}

test('TV main screen HTML has zero data-focusable elements outside the game grid', () => {
  const html = fs.readFileSync(path.join(assetsDir, 'index.html'), 'utf8');
  const tvStart = html.indexOf('<div id="tv-view"');
  const tvEnd = html.indexOf('<!-- =========================================================\r\n         SLIDE-OVER OPTIONS SIDEBAR');
  const fallbackEnd = tvEnd >= 0 ? tvEnd : html.indexOf('<div id="sidebar-overlay"');
  assert.ok(tvStart > 0 && fallbackEnd > tvStart, 'Could not slice #tv-view block');
  const tvHtml = html.slice(tvStart, fallbackEnd);
  assert.equal(/data-focusable="true"/.test(tvHtml), false, 'Static #tv-view shell must not contain focusable buttons');

  const viewsTv = fs.readFileSync(path.join(assetsDir, 'js/views-tv.js'), 'utf8');
  assert.equal(/data-focus-group="tv-consoles"/.test(viewsTv), false, 'Console rail cards must not be focusable');
  assert.equal(/tv-catalog-visibility[\s\S]{0,200}focusable\s*=\s*"true"/.test(viewsTv), false, 'Visibility button must not be focusable');
  assert.equal(/tv-repository-filter[\s\S]{0,200}focusable\s*=\s*"true"/.test(viewsTv), false, 'Repository filter button must not be focusable');

  const modalStart = html.indexOf('<div id="game-modal"');
  const modalEnd = html.indexOf('<div id="game-photo-lightbox"');
  assert.ok(modalStart > 0 && modalEnd > modalStart);
  assert.equal(/data-focusable="true"/.test(html.slice(modalStart, modalEnd)), false, 'Static #game-modal shell (including close button) must not be focusable');

  const mainJs = fs.readFileSync(path.join(assetsDir, 'js/main.js'), 'utf8');
  assert.equal(/data-modal-action="[^"]+"[\s\S]{0,120}data-focusable="true"/.test(mainJs), false, 'Game modal action buttons must use controller shortcuts, not focus cursor');
});

test('getArtUrls exposes titleUrl and titleFallbackUrl alongside boxUrl and snapUrl', () => {
  const ctx = vm.createContext({
    console,
    getSystemMeta: () => ({ id: 'snes', libretroRepo: 'Nintendo_-_Super_Nintendo_Entertainment_System', libretroCdnName: 'Nintendo - Super Nintendo Entertainment System' }),
    isMameConsole: () => false,
  });
  vm.runInContext(
    readJs('catalog.js') + '\nthis.api = { getArtUrls, artCache };',
    ctx,
    { filename: 'catalog.js' }
  );
  ctx.api.artCache.set('snes', {
    repo: 'Nintendo_-_Super_Nintendo_Entertainment_System',
    entries: {
      'Super Mario World (USA).sfc': 'Super Mario World (USA)',
      'OnlyTitle.sfc': ['BoxOnly', '', 'TitleOnly'],
    },
  });

  const full = ctx.api.getArtUrls('snes', { file: 'Super Mario World (USA).sfc', screenshots: ['https://example.org/extra.png'] });
  assert.match(full.boxUrl, /Named_Boxarts\/Super%20Mario%20World%20\(USA\)\.png$/);
  assert.match(full.snapUrl, /Named_Snaps\/Super%20Mario%20World%20\(USA\)\.png$/);
  assert.match(full.titleUrl, /Named_Titles\/Super%20Mario%20World%20\(USA\)\.png$/);
  assert.match(full.titleFallbackUrl, /Named_Titles\/Super%20Mario%20World%20\(USA\)\.png$/);
  assert.deepEqual(full.screenshots, ['https://example.org/extra.png']);

  const titleOnly = ctx.api.getArtUrls('snes', { file: 'OnlyTitle.sfc' });
  assert.match(titleOnly.snapUrl, /Named_Titles\/TitleOnly\.png$/);
  assert.equal(titleOnly.titleUrl, null, 'Do not duplicate titleUrl when snapUrl already uses Named_Titles');
});

test('gamepad maps L3 (button 10) and Z to zoomPhoto, and forwards right stick Y with deadzone', () => {
  const events = new Map();
  const frames = [];
  const actions = [];
  const stickSamples = [];
  const pad = {
    connected: true,
    index: 0,
    id: 'Pad',
    axes: [0, 0, 0, 0],
    buttons: Array.from({ length: 17 }, () => ({ pressed: false, value: 0 })),
  };
  const ctx = vm.createContext({
    window: {
      __lemuroidNativeKeyBridge: false,
      __lemuroidSetRightStickY: (v) => stickSamples.push(v),
      addEventListener: (k, fn) => events.set(k, fn),
      removeEventListener() {},
    },
    document: { hidden: false, addEventListener() {}, removeEventListener() {} },
    navigator: { getGamepads: () => [pad] },
    getSettings: () => ({ analogAsDpad: true, deadzone: 0.25 }),
    requestAnimationFrame: (fn) => { frames.push(fn); return frames.length; },
    cancelAnimationFrame() {},
  });
  vm.runInContext(readJs('gamepad.js') + '\nthis.api = { startInputLoop, stopInputLoop };', ctx);
  ctx.api.startInputLoop((action) => actions.push(action));

  // L3 press (button 10) is edge-triggered
  pad.buttons[10].pressed = true;
  frames.shift()(0);
  frames.shift()(300);
  assert.deepEqual(actions, ['zoomPhoto']);

  // Right stick Y inside deadzone produces no scroll, outside deadzone forwards quantized value, neutral resets to 0
  pad.buttons[10].pressed = false;
  pad.axes[3] = 0.1;
  frames.shift()(400);
  assert.deepEqual(stickSamples, []);

  pad.axes[3] = 0.74;
  frames.shift()(420);
  assert.deepEqual(stickSamples, [0.75]);

  pad.axes[3] = 0;
  frames.shift()(440);
  assert.deepEqual(stickSamples, [0.75, 0]);

  // Keyboard Z triggers zoomPhoto
  events.get('keydown')({ key: 'z', repeat: false, target: { tagName: 'BUTTON' }, preventDefault() {} });
  assert.deepEqual(actions, ['zoomPhoto', 'zoomPhoto']);

  ctx.api.stopInputLoop();
});

test('game modal L3 photo lightbox toggles cleanly, cycles photos, and right-stick scroll runs only while tilted', () => {
  const nodes = new Map();
  const makeNode = (id, hidden = false) => {
    const classes = new Set(hidden ? ['hidden'] : []);
    return {
      id,
      innerHTML: '',
      textContent: '',
      src: '',
      alt: '',
      scrollTop: 0,
      dataset: {},
      classList: {
        contains: (c) => classes.has(c),
        add: (c) => classes.add(c),
        remove: (c) => classes.delete(c),
        toggle: (c, force) => (force ? classes.add(c) : classes.delete(c)),
      },
      setAttribute() {},
      removeAttribute() {},
      addEventListener() {},
      querySelectorAll: () => [],
      contains: () => true,
    };
  };
  for (const id of [
    'game-modal',
    'game-modal-title',
    'game-modal-body',
    'game-modal-desc-scroll',
    'game-photo-lightbox',
    'photo-lightbox-img',
    'photo-lightbox-caption',
    'photo-lightbox-prev',
    'photo-lightbox-next',
  ]) {
    nodes.set(id, makeNode(id, id === 'game-modal' || id === 'game-photo-lightbox'));
  }

  let rafScheduled = 0;
  let rafCancelled = 0;
  const rafQueue = [];
  const focusRestores = [];
  const originEl = makeNode('thumb-0');

  const ctx = vm.createContext({
    console,
    document: {
      readyState: 'loading',
      activeElement: originEl,
      addEventListener() {},
      getElementById: (id) => nodes.get(id) || null,
    },
    window: { addEventListener() {} },
    requestAnimationFrame: (fn) => {
      rafScheduled++;
      rafQueue.push(fn);
      return rafScheduled;
    },
    cancelAnimationFrame: () => {
      rafCancelled++;
    },
    getSettings: () => ({ catalogVisibility: 'all', folders: { games: '/roms' }, consoleFolders: {} }),
    isSidebarOpen: () => false,
    getCurrentFocused: () => originEl,
    focusElement: (el) => { focusRestores.push(el); },
    focusFirst() {},
    refreshFocus() {},
    setStorageConsole() {},
    getGameKey: (_, g) => g.title,
    isFavorite: () => false,
    getArtUrls: () => ({
      boxUrl: 'https://cdn.example/box.png',
      snapUrl: 'https://cdn.example/snap.png',
      titleUrl: 'https://cdn.example/title.png',
    }),
    matchLocalRom: () => null,
    fetchEnrichedMetadata: () => new Promise(() => {}),
    formatBytes: String,
    playConfirm() {},
    playBack() {},
    playMove() {},
    playSwitch() {},
    renderTvGameGrid() {},
  });

  vm.runInContext(
    readJs('main.js') +
      `;currentEffectiveMode='tv';this.api={openGameModal,closeGameModal,handleInputAction,setRightStickY,isPhotoZoomOpen,state:()=>({idx:activeModalPhotoIndex,count:activeModalPhotos.length})};`,
    ctx
  );

  ctx.api.openGameModal('snes', { title: 'Chrono Trigger' });
  assert.equal(ctx.api.state().count, 3);
  assert.equal(ctx.api.isPhotoZoomOpen(), false);

  // Right stick scroll starts once and does not restart RAF on subsequent velocity samples
  ctx.api.setRightStickY(0.8);
  assert.equal(rafScheduled, 1);
  ctx.api.setRightStickY(1.0);
  assert.equal(rafScheduled, 1, 'Velocity change must not restart RAF loop');

  const step1 = rafQueue.shift();
  step1(100);
  assert.ok(nodes.get('game-modal-desc-scroll').scrollTop > 0, 'Description scrollTop must advance');
  assert.equal(rafScheduled, 2);

  // Neutral stick stops scroll immediately
  ctx.api.setRightStickY(0);
  assert.equal(rafCancelled, 1);

  // L3 opens photo lightbox
  ctx.api.handleInputAction('zoomPhoto');
  assert.equal(ctx.api.isPhotoZoomOpen(), true);
  assert.equal(nodes.get('photo-lightbox-img').src, 'https://cdn.example/box.png');

  // Left/Right cycles photos while zoomed
  ctx.api.handleInputAction('right');
  assert.equal(ctx.api.state().idx, 1);
  assert.equal(nodes.get('photo-lightbox-img').src, 'https://cdn.example/snap.png');

  ctx.api.handleInputAction('left');
  assert.equal(ctx.api.state().idx, 0);

  // L3 again closes photo lightbox without closing game modal and restores focus
  ctx.api.handleInputAction('zoomPhoto');
  assert.equal(ctx.api.isPhotoZoomOpen(), false);
  assert.equal(nodes.get('game-modal').classList.contains('hidden'), false);
  assert.equal(focusRestores.at(-1), originEl);

  // Back while zoomed closes lightbox first
  ctx.api.handleInputAction('zoomPhoto');
  assert.equal(ctx.api.isPhotoZoomOpen(), true);
  ctx.api.handleInputAction('back');
  assert.equal(ctx.api.isPhotoZoomOpen(), false);
  assert.equal(nodes.get('game-modal').classList.contains('hidden'), false);

  // Back again closes game modal
  ctx.api.handleInputAction('back');
  assert.equal(nodes.get('game-modal').classList.contains('hidden'), true);
});
