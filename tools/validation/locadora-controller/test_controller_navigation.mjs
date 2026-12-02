import assert from 'node:assert/strict';
import { test } from 'node:test';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
function moduleSource(name) {
  return fs.readFileSync(path.join(root, 'lemuroid-app/src/main/assets/locadoura/js', name), 'utf8')
    .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '').replace(/^export\s+/gm, '');
}
function focusHarness() {
  const elements = [];
  const document = { querySelectorAll(selector) {
    if (selector.includes('data-focus-scope')) {
      const kind = selector.includes('modal') ? 'modal' : 'sidebar';
      return elements.filter(el => el.attrs['data-focus-scope'] === kind);
    }
    return elements.filter(el => el.attrs['data-focusable'] === 'true');
  }, contains: el => el.isConnected };
  const context = vm.createContext({ document, getComputedStyle: () => ({ display: 'block', visibility: 'visible' }) });
  vm.runInContext(moduleSource('focus-engine.js') + '\nthis.api = { focusElement, focusFirst, refreshFocus, getCurrentFocused, move, setOnFocusChange };', context);
  function element(id, x, y, width = 100, height = 70, parent = null, extra = {}) {
    const classes = new Set();
    const attrs = { id, 'data-focusable': 'true', ...extra };
    const el = { attrs, parent, isConnected: true, disabled: false,
      getAttribute: name => attrs[name] ?? null,
      getBoundingClientRect: () => ({ left: x, right: x + width, top: y, bottom: y + height, width, height }),
      classList: { add: v => classes.add(v), remove: v => classes.delete(v) },
      closest(selector) {
        for (let node = this; node; node = node.parent) {
          if (selector.includes('aria-hidden') && node.attrs['aria-hidden'] === 'true') return node;
          if (selector === '.hidden' && node.hidden) return node;
          if (selector === '[inert]' && node.attrs.inert !== undefined) return node;
        }
        return null;
      },
      contains(other) { for (let node = other; node; node = node.parent) if (node === this) return true; return false; },
      querySelectorAll: () => document.querySelectorAll('[data-focusable="true"]').filter(other => other !== el && el.contains(other)),
      focus() { document.activeElement = this; }, scrollIntoView() {},
    };
    elements.push(el); return el;
  }
  return { api: context.api, element, document };
}
test('focusFirst prefers the designated safe action over DOM order', () => {
  const h = focusHarness(); h.element('delete', 0, 0);
  const preferred = h.element('cancel', 120, 0, 100, 70, null, { 'data-focus-default': 'true' });
  assert.equal(h.api.focusFirst(), preferred);
});
test('focusFirst ignores disabled and hidden default actions', () => {
  const h = focusHarness(); const fallback = h.element('fallback', 0, 0);
  const disabled = h.element('disabled', 120, 0, 100, 70, null, { 'data-focus-default': 'true' }); disabled.disabled = true;
  const hidden = h.element('hidden', 240, 0, 100, 70, null, { 'data-focus-default': 'true' }); hidden.hidden = true;
  assert.equal(h.api.focusFirst(), fallback);
});
test('D-pad stays in its row instead of selecting a closer diagonal card', () => {
  const h = focusHarness();
  const current = h.element('current', 0, 0);
  h.element('diagonal', 115, 75);
  const aligned = h.element('aligned', 260, 0);
  h.api.focusElement(current); assert.equal(h.api.move('right'), aligned);
});
test('an open modal rejects focus behind it and Back restores the origin', () => {
  const h = focusHarness(); const origin = h.element('origin', 0, 0);
  h.api.focusElement(origin);
  const modal = h.element('modal', 0, 0, 500, 300, null, { 'data-focus-scope': 'modal', 'data-focusable': 'false' });
  const cancel = h.element('cancel', 40, 40, 100, 50, modal);
  assert.equal(h.api.getCurrentFocused(), null, 'Background focus must never remain actionable during overlay entry');
  h.api.focusFirst(modal); assert.equal(h.api.focusElement(origin), null);
  assert.equal(h.api.getCurrentFocused(), cancel);
  modal.hidden = true;
  assert.equal(h.api.refreshFocus(), origin);
});
test('DOM focus moved by Tab becomes the controller target and updates callbacks', () => {
  const h = focusHarness(); const first = h.element('first', 0, 0), second = h.element('second', 120, 0);
  h.api.focusElement(first);
  const changes = []; h.api.setOnFocusChange((next, previous) => changes.push([next, previous]));
  second.focus();
  assert.equal(h.api.getCurrentFocused(), second);
  assert.equal(h.document.activeElement, second);
  assert.deepEqual(changes, [[second, first]]);
});
test('DOM focus behind an active modal is never adopted', () => {
  const h = focusHarness(); const origin = h.element('origin', 0, 0); h.api.focusElement(origin);
  const modal = h.element('modal', 0, 0, 400, 300, null, { 'data-focus-scope': 'modal', 'data-focusable': 'false' });
  const cancel = h.element('cancel', 0, 0, 100, 40, modal); h.api.focusFirst(modal);
  origin.focus(); assert.equal(h.api.getCurrentFocused(), cancel);
});
test('nested dialog restores sidebar then its original catalogue card', () => {
  const h = focusHarness(); const origin = h.element('game', 0, 0); h.api.focusElement(origin);
  const sidebar = h.element('sidebar', 0, 0, 300, 500, null, { 'data-focus-scope': 'sidebar', 'data-focusable': 'false' });
  const setting = h.element('setting', 0, 0, 100, 40, sidebar); h.api.focusFirst(sidebar);
  const modal = h.element('modal', 0, 0, 300, 300, null, { 'data-focus-scope': 'modal', 'data-focusable': 'false' });
  h.element('confirm', 0, 0, 100, 40, modal); h.api.focusFirst(modal);
  modal.hidden = true; assert.equal(h.api.refreshFocus(), setting);
  sidebar.hidden = true; assert.equal(h.api.refreshFocus(), origin);
});
test('long dialog navigation never evicts the originating game', () => {
  const h = focusHarness(); const origin = h.element('game', 0, 0); h.api.focusElement(origin);
  const modal = h.element('modal', 0, 0, 300, 300, null, { 'data-focus-scope': 'modal', 'data-focusable': 'false' });
  for (let index = 0; index < 80; index++) h.api.focusElement(h.element(`choice-${index}`, 0, index * 20, 100, 20, modal));
  modal.hidden = true; assert.equal(h.api.refreshFocus(), origin);
});
test('a recreated game card retains focus by stable game identity', () => {
  const h = focusHarness(); h.element('header', 0, 0);
  const old = h.element('', 200, 200, 100, 70, null, { 'data-tv-game-key': 'PSP|game.cso', 'data-focus-group': 'tv-games' });
  h.api.focusElement(old); old.isConnected = false;
  h.element('', 0, 200, 100, 70, null, { 'data-tv-game-key': 'PSP|other.cso', 'data-focus-group': 'tv-games' });
  const replacement = h.element('', 200, 200, 100, 70, null, { 'data-tv-game-key': 'PSP|game.cso', 'data-focus-group': 'tv-games' });
  assert.equal(h.api.refreshFocus(), replacement);
});
test('deleting a focused card continues at the nearest remaining game', () => {
  const h = focusHarness(); h.element('header', 0, 0);
  const old = h.element('deleted', 200, 200, 100, 70, null, { 'data-focus-group': 'tv-games' }); h.api.focusElement(old); old.isConnected = false;
  const next = h.element('next', 200, 200, 100, 70, null, { 'data-focus-group': 'tv-games' });
  assert.equal(h.api.refreshFocus(), next);
});
function inputHarness(settings = {}, nativeBridge = false) {
  const events = new Map(), frames = [], actions = [];
  const pad = { connected: true, index: 0, id: 'test', axes: [0, 0], buttons: Array.from({ length: 17 }, () => ({ pressed: false, value: 0 })) };
  const context = vm.createContext({
    window: { __lemuroidNativeKeyBridge: nativeBridge, addEventListener: (key, fn) => events.set(key, fn), removeEventListener() {} },
    document: { hidden: false, addEventListener() {}, removeEventListener() {} },
    navigator: { getGamepads: () => [pad] }, getSettings: () => ({ analogAsDpad: true, deadzone: 0.25, ...settings }),
    requestAnimationFrame: fn => { frames.push(fn); return frames.length; }, cancelAnimationFrame() {},
  });
  vm.runInContext(moduleSource('gamepad.js') + '\nthis.api = { startInputLoop, stopInputLoop };', context);
  context.api.startInputLoop(action => actions.push(action));
  return { pad, actions, tick: now => frames.shift()(now),
    key(key, repeat = false, target = { tagName: 'BUTTON' }) { let prevented = false; events.get('keydown')({ key, repeat, target, preventDefault() { prevented = true; } }); return prevented; },
    close: () => context.api.stopInputLoop(),
  };
}
test('diagonal stick movement emits one dominant cardinal direction', () => {
  const h = inputHarness(); h.pad.axes = [0.7, 0.9]; h.tick(0); assert.deepEqual(h.actions, ['down']); h.close();
});
test('D-pad takes priority over analog drift without duplicate or diagonal moves', () => {
  const h = inputHarness(); h.pad.axes = [0.8, 0]; h.pad.buttons[12].pressed = true; h.tick(0);
  assert.deepEqual(h.actions, ['up']); h.close();
});
test('held confirm is edge triggered while held direction repeats after delay', () => {
  const h = inputHarness(); h.pad.buttons[0].pressed = true; h.pad.buttons[15].pressed = true;
  h.tick(0); h.tick(100); h.tick(220); h.tick(310);
  assert.deepEqual(h.actions, ['right', 'confirm', 'right', 'right']); h.close();
});
test('Escape and editable Enter do not repeat or also activate native defaults', () => {
  const h = inputHarness(); h.key('Escape'); h.key('Escape', true);
  const target = { tagName: 'INPUT', dataset: { gamepadConfirm: 'true' } };
  assert.equal(h.key('Enter', false, target), true); h.key('Enter', true, target);
  assert.deepEqual(h.actions, ['back', 'confirm']); h.close();
});
test('native bridge disables duplicate button polling while keeping analog navigation', () => {
  const h = inputHarness({}, true); h.pad.buttons[0].pressed = true; h.pad.buttons[8].pressed = true; h.pad.axes = [-0.9, 0]; h.tick(0);
  assert.deepEqual(h.actions, ['left']); h.close();
});
test('invalid or zero deadzone never turns a neutral stick into a direction', () => {
  for (const deadzone of [0, -1, NaN]) { const h = inputHarness({ deadzone }); h.tick(0); assert.deepEqual(h.actions, []); h.close(); }
});
