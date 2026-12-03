import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
function readModule(name) {
  return fs.readFileSync(path.join(root, 'lemuroid-app/src/main/assets/locadoura/js', name), 'utf8')
    .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '')
    .replace(/^export\s+/gm, '');
}

// Execute the actual router module, with bootstrap registered but never invoked.
// DOM doubles only expose modal visibility; no browser-layout claim is made here.
function dashboardHarness(mode = 'mobile', visibility = 'all') {
  const settings = { catalogVisibility: visibility, gamepadStyle: 'xbox', analogAsDpad: false };
  const openModals = new Set();
  const updates = [];
  let sidebarOpen = false;
  let switchSounds = 0;
  const context = vm.createContext({
    console,
    document: {
      readyState: 'loading',
      addEventListener() {},
      getElementById(id) {
        if (!id.endsWith('-modal')) return null;
        return { classList: { contains: (name) => name === 'hidden' && !openModals.has(id) } };
      },
    },
    getSettings: () => settings,
    updateSetting: (key, value) => { settings[key] = value; updates.push([key, value]); },
    isSidebarOpen: () => sidebarOpen,
    playSwitch: () => { switchSounds++; },
  });
  vm.runInContext(readModule('repository-filter.js') + '\n' + readModule('main.js') + `
    this.api = {
      dispatch: handleInputAction,
      setMode(mode) { currentEffectiveMode = mode; },
      source() { return getRepositoryFilter(currentConsoleId); },
      setConsole(id) { currentConsoleId = id; currentGames = [{_sourceId:"cso",_sourceLabel:"PSP CSO"},{_sourceId:"psn",_sourceLabel:"PSP PSN"}]; },
    };
  `, context, { filename: 'locadora/main.js', timeout: 1000 });
  context.api.setMode(mode);
  return {
    settings, updates, openModals, api: context.api,
    setSidebar(open) { sidebarOpen = open; },
    sounds: () => switchSounds,
  };
}

function gamepadHarness(listener = () => {}, nativeBridge = false) {
  const keyboardEvents = new Map();
  const frames = [];
  const actions = [];
  const pad = {
    connected: true, id: 'Validation controller', mapping: 'standard', index: 0, axes: [0, 0],
    buttons: Array.from({ length: 17 }, () => ({ pressed: false, value: 0 })),
  };
  const context = vm.createContext({
    console,
    window: {
      __lemuroidNativeKeyBridge: nativeBridge,
      addEventListener: (name, callback) => keyboardEvents.set(name, callback),
      removeEventListener: (name) => keyboardEvents.delete(name),
    },
    document: { hidden: false, addEventListener() {}, removeEventListener() {} },
    navigator: { getGamepads: () => [pad] },
    getSettings: () => ({ analogAsDpad: false, gamepadStyle: 'xbox' }),
    requestAnimationFrame: (callback) => { frames.push(callback); return frames.length; },
    cancelAnimationFrame() {},
  });
  vm.runInContext(readModule('gamepad.js') + '\nthis.api = { startInputLoop, stopInputLoop };', context,
    { filename: 'locadora/gamepad.js', timeout: 1000 });
  context.api.startInputLoop((action, source) => { actions.push([action, source]); listener(action); });
  return {
    pad, actions,
    key(key, { target = { tagName: 'BUTTON' }, repeat = false } = {}) {
      let prevented = false;
      keyboardEvents.get('keydown')({ key, target, repeat, preventDefault() { prevented = true; } });
      return prevented;
    },
    tick(now) {
      const callback = frames.shift();
      assert.equal(typeof callback, 'function', 'A connected pad must keep its polling frame scheduled');
      callback(now);
    },
    close() { context.api.stopInputLoop(); },
  };
}

let passed = 0;
function test(name, run) {
  run();
  passed++;
  console.log(`PASS ${name}`);
}

test('H toggles visibility in portrait mobile; key repeat cannot undo it', () => {
  const dashboard = dashboardHarness();
  const input = gamepadHarness(dashboard.api.dispatch);
  assert.equal(input.key('h'), true);
  assert.equal(dashboard.settings.catalogVisibility, 'available');
  assert.equal(input.key('h', { repeat: true }), true);
  assert.equal(dashboard.updates.length, 1);
  input.key('H');
  assert.equal(dashboard.settings.catalogVisibility, 'all');
  assert.deepEqual(input.actions, [['toggleDownloaded', 'keyboard'], ['toggleDownloaded', 'keyboard']]);
  assert.equal(dashboard.sounds(), 2);
  input.close();
});

test('H stays text in editable controls and does not prevent their default input', () => {
  const input = gamepadHarness();
  for (const target of [{ tagName: 'INPUT' }, { tagName: 'TEXTAREA' }, { tagName: 'SELECT' },
    { tagName: 'DIV', isContentEditable: true }]) {
    assert.equal(input.key('h', { target }), false);
    assert.equal(input.key('H', { target }), false);
  }
  assert.equal(input.actions.length, 0);
  input.close();
});

test('holding standard button 8 emits once; releasing permits the next toggle', () => {
  const dashboard = dashboardHarness('tv');
  const input = gamepadHarness(dashboard.api.dispatch);
  input.pad.buttons[8] = { pressed: true, value: 1 };
  input.tick(0);
  input.tick(300);
  input.tick(1000);
  assert.deepEqual(input.actions, [['toggleDownloaded', 'gamepad']]);
  assert.equal(dashboard.settings.catalogVisibility, 'available');
  input.pad.buttons[8] = { pressed: false, value: 0 };
  input.tick(1100);
  input.pad.buttons[8] = { pressed: true, value: 1 };
  input.tick(1200);
  assert.equal(input.actions.length, 2);
  assert.equal(dashboard.settings.catalogVisibility, 'all');
  input.close();
});

test('native bridge owns Select: browser button 8 never duplicates its dispatch', () => {
  const dashboard = dashboardHarness('tv');
  const input = gamepadHarness(dashboard.api.dispatch, true);
  input.pad.buttons[8] = { pressed: true, value: 1 };
  dashboard.api.dispatch('toggleDownloaded'); // One Android KEYCODE_BUTTON_SELECT dispatch.
  input.tick(0);
  input.tick(400);
  input.tick(900);
  assert.deepEqual(input.actions, []);
  assert.equal(dashboard.updates.length, 1);
  assert.equal(dashboard.settings.catalogVisibility, 'available');
  input.close();
});

test('router changes only catalog visibility in mobile and TV, including downloaded-only state', () => {
  for (const mode of ['mobile', 'tv']) {
    for (const previous of ['all', 'available', 'downloaded']) {
      const dashboard = dashboardHarness(mode, previous);
      dashboard.api.dispatch('toggleDownloaded');
      assert.deepEqual(dashboard.updates, [['catalogVisibility', previous === 'available' ? 'all' : 'available']]);
    }
  }
});

test('every modal and sidebar blocks the global visibility shortcut without sound or writes', () => {
  for (const mode of ['mobile', 'tv']) {
    const dashboard = dashboardHarness(mode);
    for (const id of ['search-modal', 'game-modal', 'utility-modal', 'confirm-modal']) {
      dashboard.openModals.add(id);
      dashboard.api.dispatch('toggleDownloaded');
      dashboard.openModals.delete(id);
      assert.equal(dashboard.updates.length, 0, `${mode}: ${id} must keep its catalog stable`);
    }
    dashboard.setSidebar(true);
    dashboard.api.dispatch('toggleDownloaded');
    assert.equal(dashboard.updates.length, 0);
    assert.equal(dashboard.sounds(), 0);
    dashboard.setSidebar(false);
    dashboard.api.dispatch('toggleDownloaded');
    assert.equal(dashboard.updates.length, 1, 'Shortcut must recover after an overlay closes');
  }
});

test('R3 and R cycle the current console repositories once, independently of downloaded visibility', () => {
  const dashboard = dashboardHarness('tv');
  dashboard.api.setConsole('psp');
  const input = gamepadHarness(dashboard.api.dispatch);
  input.pad.buttons[11] = { pressed: true, value: 1 };
  input.tick(0); input.tick(400);
  assert.equal(dashboard.api.source(), 'cso');
  input.key('r'); assert.equal(dashboard.api.source(), 'psn');
  input.key('r', { repeat: true }); assert.equal(dashboard.api.source(), 'psn');
  input.key('R'); assert.equal(dashboard.api.source(), 'all');
  assert.equal(dashboard.settings.catalogVisibility, 'all');
  input.key('r'); dashboard.api.setConsole('snes');
  assert.equal(dashboard.api.source(), 'all');
  dashboard.api.setConsole('psp'); assert.equal(dashboard.api.source(), 'cso');
  input.close();
});

test('R3 belongs to Android bridge; source shortcut cannot change a modal or typed text', () => {
  const dashboard = dashboardHarness('mobile'); dashboard.api.setConsole('psp');
  const input = gamepadHarness(dashboard.api.dispatch, true);
  input.pad.buttons[11] = { pressed: true, value: 1 }; input.tick(0);
  assert.equal(input.actions.length, 0);
  for (const tagName of ['INPUT','TEXTAREA','SELECT']) assert.equal(input.key('r', {target:{tagName}}), false);
  for (const id of ['search-modal', 'game-modal', 'utility-modal', 'confirm-modal']) {
    dashboard.openModals.add(id); dashboard.api.dispatch('cycleRepository'); dashboard.openModals.delete(id);
    assert.equal(dashboard.api.source(), 'all');
  }
  dashboard.setSidebar(true); dashboard.api.dispatch('cycleRepository'); assert.equal(dashboard.api.source(), 'all');
  dashboard.setSidebar(false); dashboard.api.dispatch('cycleRepository'); assert.equal(dashboard.api.source(), 'cso');
  input.close();
});

console.log(`${passed} catalog shortcut checks passed (actual production routers, isolated DOM/input doubles).`);
