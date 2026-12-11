import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../../../lemuroid-app/src/main/assets/locadoura/js/library-sync.js', import.meta.url), 'utf8')
  .replace(/^import[^\n]+\n/gm, '').replace(/export /g, '');
const file = (docId, name = 'Same.sfc', extra = {}) => ({ name, docId, size: 100, ...extra });
const snapshot = (filesByConsole = {}, extra = {}) => ({ complete: true, filesByConsole, defaultFiles: [], ...extra });
function harness() {
  let response = snapshot();
  let deleted = true;
  const deletes = [];
  const native = {
    async scanFolders() { return response; },
    async deleteLocalFile(args) { deletes.push(args); return { deleted }; },
  };
  const context = vm.createContext({
    window: { Capacitor: { Plugins: { LocadouraNative: native } } },
    getSettings: () => ({}), isMameConsole: (id) => id === 'mame',
  });
  vm.runInContext(source + ';this.api={syncLocalLibrary,registerLocalFile,deleteLocalRom,matchLocalRom,getUnifiedLibrary,getSyncStatus};', context);
  const api = context.api;
  return {
    api, deletes,
    async scan(next) { response = next; return api.syncLocalLibrary(); },
    failDeletion() { deleted = false; },
    async items() { return (await api.getUnifiedLibrary([])).items; },
  };
}

test('Biblioteca uses Jogar metadata immediately without loading any remote catalog or art', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://one', 'ROM.sfc', {
    title: 'Indexed title', customName: 'My title', customCoverUri: 'content://cover', gameId: 42,
  })] }));
  let remoteCalls = 0;
  const never = () => { remoteCalls++; return new Promise(() => {}); };
  const result = await h.api.getUnifiedLibrary([{ id: 'snes', shortName: 'SNES' }], never, never);
  assert.equal(remoteCalls, 0);
  assert.equal(result.items[0].game.title, 'My title');
  assert.equal(result.items[0].game.boxUrl, 'content://cover');
  assert.equal(result.items[0].game.gameId, 42);
  assert.equal(result.items[0].match.docId, 'content://one');
});

test('same-name files retain separate document identities; deleting one cannot remove the other', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://a'), file('content://b')] }));
  const first = await h.items();
  assert.equal(first.length, 2);
  assert.equal(h.api.getSyncStatus().lastTotalFiles, 2);
  assert.equal(await h.api.deleteLocalRom('snes', first[0].match), true);
  const remaining = await h.items();
  assert.equal(remaining.length, 1);
  assert.equal(remaining[0].match.docId, 'content://b');
  assert.equal(h.api.matchLocalRom('snes', { file: 'Same.sfc' }).docId, 'content://b');
  assert.equal(h.deletes[0].docId, 'content://a');
});

test('local view cache is reused until document revision or console labels change', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://one')] }));
  const consoles = [{ id: 'snes', shortName: 'SNES' }];
  const first = await h.api.getUnifiedLibrary(consoles);
  assert.equal(await h.api.getUnifiedLibrary(consoles), first);
  const renamed = await h.api.getUnifiedLibrary([{ id: 'snes', shortName: 'Super Nintendo' }]);
  assert.notEqual(renamed, first);
  assert.equal(renamed.items[0].consoleName, 'Super Nintendo');
  h.api.registerLocalFile('snes', 'New.sfc', 10, 'content://new');
  const changed = await h.api.getUnifiedLibrary(consoles);
  assert.notEqual(changed, first);
  assert.equal(changed.items.length, 2);
});

test('repeated equivalent native snapshots retain revision and warm local view despite response order', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://a'), file('content://b', 'Other.sfc')] }));
  const first = await h.api.getUnifiedLibrary([]);
  const revision = h.api.getSyncStatus().revision;
  await h.scan(snapshot({ snes: [file('content://b', 'Other.sfc'), file('content://a')] }));
  assert.equal(h.api.getSyncStatus().revision, revision);
  assert.equal(await h.api.getUnifiedLibrary([]), first);
  await h.scan(snapshot({ snes: [file('content://a', 'Same.sfc', { title: 'New title' }), file('content://b', 'Other.sfc')] }));
  assert.equal(h.api.getSyncStatus().revision, revision + 1);
  assert.notEqual(await h.api.getUnifiedLibrary([]), first);
});

test('local view exposes a scan error while retaining its cached rows', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://a')] }));
  const first = await h.api.getUnifiedLibrary([]);
  await h.scan({ error: 'USB detached' });
  const failed = await h.api.getUnifiedLibrary([]);
  assert.equal(failed.items, first.items);
  assert.equal(failed.error, 'USB detached');
});

test('deleted files stay absent through later stale Jogar snapshots until a complete scan acknowledges deletion', async () => {
  const h = harness();
  const old = snapshot({ snes: [file('content://old')] });
  await h.scan(old);
  await h.api.deleteLocalRom('snes', (await h.items())[0].match);
  await h.scan(old);
  await h.scan(old);
  assert.equal((await h.items()).length, 0);
  await h.scan(snapshot()); // Native DB has now caught up, retiring the tombstone.
  await h.scan(old); // A subsequent actual re-add may legitimately appear again.
  assert.equal((await h.items()).length, 1);
});

test('registrations survive DB lag, then an acknowledged complete scan permits later external removal', async () => {
  const h = harness();
  h.api.registerLocalFile('snes', 'New.sfc', 10, 'content://new');
  await h.scan(snapshot());
  assert.equal((await h.items()).length, 1);
  await h.scan(snapshot({ snes: [file('content://new', 'New.sfc', { title: 'Indexed new' })] }));
  assert.equal((await h.items())[0].game.title, 'Indexed new');
  await h.scan(snapshot());
  assert.equal((await h.items()).length, 0);
});

test('partial, malformed and failed native snapshots cannot turn missing listings into an empty library', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://known')] }));
  await h.scan(snapshot({ snes: [file('content://new', 'New.sfc')] }, { complete: false, error: 'USB unavailable' }));
  assert.equal((await h.items()).length, 2);
  assert.match(h.api.getSyncStatus().error, /USB/);
  await h.scan({ complete: true, error: 'listing failed' });
  assert.equal((await h.items()).length, 2);
  await h.scan(null);
  assert.equal((await h.items()).length, 2);
  await h.scan(snapshot({ snes: null }));
  assert.equal((await h.items()).length, 2);
  await h.scan(snapshot());
  assert.equal((await h.items()).length, 0);
});

test('unknown catalog consoles remain visible and documents repeated in the default index are deduplicated', async () => {
  const h = harness();
  const known = file('content://known', 'Unknown.format');
  await h.scan(snapshot({ newly_supported: [known] }, { defaultFiles: [known, file('content://local', 'Other.zip')] }));
  const items = await h.items();
  assert.equal(items.length, 2);
  assert.equal(items[0].consoleId, 'newly_supported');
  assert.equal(items[1].consoleId, 'local');
  assert.equal(h.api.getSyncStatus().lastTotalFiles, 2);
});

test('failed deletion does not mutate the index or hide a same-name file in another console', async () => {
  const h = harness();
  await h.scan(snapshot({ snes: [file('content://snes')], gba: [file('content://gba')] }));
  h.failDeletion();
  assert.equal(await h.api.deleteLocalRom('snes', (await h.items())[0].match), false);
  assert.equal((await h.items()).length, 2);
  assert.equal(h.api.getSyncStatus().lastTotalFiles, 2);
});


test('shared-folder downloads are scoped to their inferred platform, including ZIP inner names', async () => {
  const h = harness();
  await h.scan(snapshot({}, {defaultFiles: [
    file('content://snes', 'Same.sfc'),
    file('content://gba', 'Other.zip', {innerName: 'Same.gba'}),
    file('content://unknown', 'Unknown.zip'),
  ]}));
  assert.equal(h.api.matchLocalRom('snes', {title: 'Same', file: 'Same.zip'}).docId, 'content://snes');
  assert.equal(h.api.matchLocalRom('gba', {title: 'Same', file: 'Same.zip'}).docId, 'content://gba');
  assert.equal(h.api.matchLocalRom('nes', {title: 'Same', file: 'Same.zip'}), null);
  assert.equal(h.api.matchLocalRom('snes', {title: 'Unknown', file: 'Unknown.zip'}), null);
  assert.equal((await h.items()).length, 3, 'unclassified files remain visible locally');
  await h.scan(snapshot({}, {defaultFiles: [file('content://replacement', 'Same.nes')]}));
  assert.equal(h.api.matchLocalRom('snes', {title: 'Same'}), null, 'replaced snapshot cannot reuse a stale platform cache');
  assert.equal(h.api.matchLocalRom('nes', {title: 'Same'}).docId, 'content://replacement');
});
