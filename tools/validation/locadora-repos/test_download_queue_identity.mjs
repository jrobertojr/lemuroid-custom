import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../../../lemuroid-app/src/main/assets/locadoura/js/download-queue.js', import.meta.url), 'utf8')
  .replace(/^import[^\n]+\n/gm, '').replace(/export /g, '');
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r; }); return {promise, resolve}; };
function harness() {
  let listener;
  const calls = [], registrations = [];
  const native = {
    addListener(name, callback) { listener = callback; },
    downloadFile(request) { const gate = deferred(); calls.push({request, gate}); return gate.promise; },
    async cancelDownload() {},
  };
  const ctx = vm.createContext({window: {Capacitor: {Plugins: {LocadouraNative: native}}},
    getSettings: () => ({folderUris: {games: 'content://tree'}}),
    resolveDownloadTarget: async () => ({url: 'https://example.invalid/game.zip'}),
    getDownloadUrl: () => null, registerLocalFile: (...args) => registrations.push(args),
  });
  vm.runInContext(source + ';this.api={enqueueDownload,getDownloadQueue,getActiveDownloadCount};', ctx);
  return {api: ctx.api, calls, registrations, emit: event => listener(event)};
}
const tick = () => new Promise(resolve => setImmediate(resolve));

test('completed progress never registers an anonymous duplicate before authoritative SAF publication', async () => {
  const h = harness();
  const transfer = h.api.enqueueDownload('snes', {file: 'Game.sfc'});
  await tick();
  h.emit({id: h.calls[0].request.id, status: 'completed', bytesDownloaded: 10});
  assert.equal(h.registrations.length, 0);
  h.calls[0].gate.resolve({ok: true, docUri: 'content://published', bytesDownloaded: 10});
  await transfer;
  assert.equal(h.registrations.length, 1);
  assert.equal(h.registrations[0][3], 'content://published');
  assert.equal(h.registrations[0][4], 'content://tree');
});

test('missing publication acknowledgement cannot produce a completed download or local library entry', async () => {
  const h = harness();
  const transfer = h.api.enqueueDownload('gba', {file: 'Game.gba'});
  await tick(); h.calls[0].gate.resolve({ok: false, error: 'Incomplete'}); await transfer;
  assert.equal(h.registrations.length, 0);
  assert.equal(h.api.getDownloadQueue()[0].status, 'failed');
  assert.equal(h.api.getDownloadQueue()[0].error, 'Incomplete');
});

test('history limit never evicts an active transfer and prunes completed history first', async () => {
  const h = harness();
  const transfers = [];
  for (let i = 0; i < 101; i++) transfers.push(h.api.enqueueDownload('nes', {file: `Game${i}.nes`}));
  await tick();
  assert.equal(h.api.getActiveDownloadCount(), 101);
  const oldestId = h.calls[0].request.id;
  h.emit({id: oldestId, status: 'downloading', bytesDownloaded: 3});
  assert.equal(h.api.getDownloadQueue().find(item => item.id === oldestId).bytesDownloaded, 3);
  h.calls[50].gate.resolve({ok: true, docUri: 'content://finished', bytesDownloaded: 8});
  await transfers[50];
  const next = h.api.enqueueDownload('nes', {file: 'Next.nes'}); await tick();
  assert.equal(h.api.getActiveDownloadCount(), 101);
  assert.ok(h.api.getDownloadQueue().some(item => item.id === oldestId));
  assert.ok(!h.api.getDownloadQueue().some(item => item.id === h.calls[50].request.id));
  // Settle promises without network or native files.
  for (const call of h.calls) call.gate.resolve({cancelled: true});
  await Promise.all([...transfers, next]);
});
