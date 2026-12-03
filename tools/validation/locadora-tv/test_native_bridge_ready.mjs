import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const mainPath = path.join(root, 'lemuroid-app/src/main/assets/locadoura/js/main.js');
const source = fs.readFileSync(mainPath, 'utf8')
  .replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm, '')
  .replace(/^export\s+/gm, '');
function harness({ android = true, ready = false } = {}) {
  const events = new Map();
  const timers = new Map();
  const order = [];
  let nextTimer = 0;
  const window = {
    addEventListener(name, callback) {
      if (!events.has(name)) events.set(name, new Set());
      events.get(name).add(callback);
    },
    removeEventListener(name, callback) { events.get(name)?.delete(callback); },
  };
  if (android) window.LemuroidLocadoraNative = {};
  if (ready) window.Capacitor = { Plugins: { LocadouraNative: {} } };
  const context = vm.createContext({
    window,
    document: { readyState: 'loading', addEventListener() {}, getElementById() { return null; } },
    console: { error() { order.push('error'); } },
    setTimeout(callback, ms) { const id = ++nextTimer; timers.set(id, { callback, ms }); return id; },
    clearTimeout(id) { timers.delete(id); },
    reloadSettingsFromStorage() { order.push('settings'); },
  });
  vm.runInContext(source + `
    prepareDashboard = async () => { testOrder.push('prepare/config'); };
    showToast = () => {};
    this.api = { waitForNativeBridge, bootstrap };
  `, Object.assign(context, { testOrder: order }));
  return {
    window, order, timers, api: context.api,
    listenerCount: () => events.get('lemuroid-native-ready')?.size || 0,
    emit() { for (const callback of [...events.get('lemuroid-native-ready') || []]) callback(); },
  };
}

// A delayed Android bridge must hold all config/catalog initialization until ready.
{
  const h = harness();
  const pending = h.api.bootstrap();
  await Promise.resolve();
  assert.deepEqual(h.order, []);
  assert.equal(h.listenerCount(), 1);
  assert.equal([...h.timers.values()][0].ms, 30000);
  h.emit(); // Spurious events cannot initialize with an absent plugin.
  await Promise.resolve();
  assert.deepEqual(h.order, []);
  h.window.Capacitor = { Plugins: { LocadouraNative: {} } };
  h.emit();
  await pending;
  assert.deepEqual(h.order, ['settings', 'prepare/config']);
  assert.equal(h.listenerCount(), 0);
  assert.equal(h.timers.size, 0);
  h.emit();
  assert.deepEqual(h.order, ['settings', 'prepare/config']);
}
console.log('PASS late native bridge gates settings/config and cleans listener/watchdog');

for (const options of [{ android: true, ready: true }, { android: false, ready: false }]) {
  const h = harness(options);
  await h.api.bootstrap();
  assert.deepEqual(h.order, ['settings', 'prepare/config']);
  assert.equal(h.listenerCount(), 0);
  assert.equal(h.timers.size, 0);
}
console.log('PASS already-ready native bridge and ordinary web initialize immediately');

{
  const h = harness();
  const pending = h.api.waitForNativeBridge();
  const failure = assert.rejects(pending, /ponte Android/);
  [...h.timers.values()][0].callback();
  await failure;
  assert.equal(h.listenerCount(), 0);
  assert.equal(h.timers.size, 0);
}
console.log('PASS native timeout rejects explicitly and releases listener/watchdog');

{
  const h = harness();
  const pending = h.api.bootstrap();
  [...h.timers.values()][0].callback();
  await pending;
  assert.deepEqual(h.order, ['error']);
  assert.equal(h.listenerCount(), 0);
  assert.equal(h.timers.size, 0);
}
console.log('PASS timeout never falls through to web settings or config/catalog queries');

const kotlin = fs.readFileSync(path.join(root, 'lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/hub/LocadoraWebActivity.kt'), 'utf8');
const readyAt = kotlin.indexOf("window.dispatchEvent(new Event('lemuroid-native-ready'))");
for (const marker of [
  'window.Capacitor.Plugins.LocadouraNative = {',
  'window.__lemuroidGlobalRomUri =',
  'window.__lemuroidDiscoveredFolders =',
  "localStorage.setItem('locadoura_settings_v1'",
]) assert.ok(kotlin.indexOf(marker) >= 0 && kotlin.indexOf(marker) < readyAt, marker);
assert.ok(readyAt < kotlin.indexOf("if (typeof window.__lemuroidSyncLibrary === 'function')"));
console.log('PASS Android ready event follows plugin, SAF metadata and settings injection');
