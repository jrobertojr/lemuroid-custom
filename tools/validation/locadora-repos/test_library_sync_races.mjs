import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../../../lemuroid-app/src/main/assets/locadoura/js/library-sync.js', import.meta.url), 'utf8')
  .replace(/^import[^\n]+\n/gm, '').replace(/export /g, '');
const deferred = () => { let resolve, reject; const promise = new Promise((a,b) => { resolve=a; reject=b; }); return {promise,resolve,reject}; };
const snapshot = (files=[]) => ({filesByConsole:{snes:files},defaultFiles:[],totalScanned:files.length});
function setup() {
  const scans=[], events=[];
  const native = {
    scanFolders(options) { const gate=deferred(); scans.push({gate,options}); return gate.promise; },
    async deleteLocalFile() { return {deleted:true}; },
  };
  const context=vm.createContext({console,window:{Capacitor:{Plugins:{LocadouraNative:native}}},getSettings:()=>({}),isMameConsole:()=>false});
  vm.runInContext(source+';this.api={syncLocalLibrary,registerLocalFile,deleteLocalRom,matchLocalRom,getSyncStatus,subscribeLibrarySync};',context);
  context.api.subscribeLibrarySync(s=>events.push(s));
  return {api:context.api,scans,events};
}
const game={file:'Concurrent.sfc',title:'Concurrent'};
const file={name:game.file,size:123,docId:'content://file',treeUri:'content://tree'};
const tick=()=>new Promise(resolve=>setImmediate(resolve));

test('registration during shared scan survives stale snapshot and notifies a new revision immediately',async()=>{
  const {api,scans,events}=setup();
  const first=api.syncLocalLibrary();
  assert.equal(api.syncLocalLibrary(),first);
  await tick();assert.equal(scans.length,1);
  const revision=api.getSyncStatus().revision;
  api.registerLocalFile('snes',game.file,123,file.docId,file.treeUri);
  assert.equal(api.matchLocalRom('snes',game).localName,game.file);
  assert.equal(events.at(-1).isSyncing,true);
  assert.ok(events.at(-1).revision>revision);
  scans[0].gate.resolve(snapshot());await first;
  assert.equal(api.matchLocalRom('snes',game).docId,file.docId);
  assert.equal(api.getSyncStatus().lastTotalFiles,1);
});

test('successful deletion during scan is replayed and archive aliases cannot resurrect a ROM',async()=>{
  const {api,scans}=setup();
  const archived={name:'archive.zip',innerName:game.file,size:123,docId:file.docId,treeUri:file.treeUri};
  const initial=api.syncLocalLibrary();await tick();scans[0].gate.resolve(snapshot([archived]));await initial;
  assert.ok(api.matchLocalRom('snes',game));
  const next=api.syncLocalLibrary();await tick();
  assert.equal(await api.deleteLocalRom('snes',api.matchLocalRom('snes',game)),true);
  assert.equal(api.matchLocalRom('snes',game),null);
  scans[1].gate.resolve(snapshot([archived]));await next;
  assert.equal(api.matchLocalRom('snes',game),null);
  assert.equal(api.matchLocalRom('snes',{file:'archive.zip'}),null);
  assert.equal(api.getSyncStatus().lastTotalFiles,0);
});

test('scan errors preserve concurrent registration/deletion and release the shared promise',async()=>{
  const {api,scans}=setup();
  api.registerLocalFile('snes','Keep.sfc',5);
  const keep={file:'Keep.sfc',title:'Keep'};
  const loading=api.syncLocalLibrary();await tick();
  await api.deleteLocalRom('snes',api.matchLocalRom('snes',keep));
  api.registerLocalFile('snes',game.file,123);
  scans[0].gate.reject(new Error('offline'));await loading;
  assert.ok(api.matchLocalRom('snes',game));
  assert.equal(api.matchLocalRom('snes',keep),null);
  assert.equal(api.getSyncStatus().isSyncing,false);
  const retry=api.syncLocalLibrary();await tick();assert.equal(scans.length,2);
  scans[1].gate.resolve(snapshot([file]));await retry;
  assert.ok(api.matchLocalRom('snes',game));
});

test('journal order preserves a later registration after deletion and does not double count scan hits',async()=>{
  const {api,scans}=setup();
  api.registerLocalFile('snes',game.file,123);
  const loading=api.syncLocalLibrary();await tick();
  await api.deleteLocalRom('snes',api.matchLocalRom('snes',game));
  api.registerLocalFile('snes',game.file,456,'content://replacement');
  scans[0].gate.resolve(snapshot([file]));await loading;
  assert.equal(api.matchLocalRom('snes',game).localSize,456);
  assert.equal(api.matchLocalRom('snes',game).docId,'content://replacement');
  assert.equal(api.getSyncStatus().lastTotalFiles,1);
});

test('triggerRescan requested during a regular scan is coalesced into a serial second scan',async()=>{
  const {api,scans}=setup();
  const first=api.syncLocalLibrary();await tick();
  assert.equal(api.syncLocalLibrary({triggerRescan:true}),first);
  assert.equal(api.syncLocalLibrary({triggerRescan:true}),first);
  assert.equal(scans.length,1);
  scans[0].gate.resolve(snapshot());await tick();
  assert.equal(scans.length,2);
  assert.equal(scans[1].options.triggerRescan,true);
  scans[1].gate.resolve(snapshot());await first;
  assert.equal(scans.length,2);
});

test('triggerRescan requested before the first native call is retained',async()=>{
  const {api,scans}=setup();
  const first=api.syncLocalLibrary();
  assert.equal(api.syncLocalLibrary({triggerRescan:true}),first);
  await tick();assert.equal(scans.length,1);assert.equal(scans[0].options.triggerRescan,true);
  scans[0].gate.resolve(snapshot());await first;
  assert.equal(scans.length,1);
});
