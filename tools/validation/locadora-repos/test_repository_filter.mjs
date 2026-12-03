import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const base = new URL('../../../lemuroid-app/src/main/assets/locadoura/js/', import.meta.url);
const read = name => fs.readFileSync(new URL(name,base),'utf8').replace(/^import[\s\S]*?from\s+"[^"\n]+";\s*/gm,'').replace(/^export\s+/gm,'');
function harness() {
  const ctx=vm.createContext({document:{readyState:'loading',addEventListener(){}},console});
  vm.runInContext(read('repository-filter.js')+`;this.api={getRepositoryFilter,setRepositoryFilter,getRepositoryOptions,matchesRepository,subscribeRepositoryFilter};`,ctx);
  return ctx.api;
}
test('repository choice survives partial data and remains independent per console',()=>{
  const h=harness(), events=[];const stop=h.subscribeRepositoryFilter((...x)=>events.push(x));
  h.setRepositoryFilter('psp','psn');h.setRepositoryFilter('psp','psn');
  assert.equal(events.length,1);assert.equal(events[0][0],'psp');
  assert.equal(h.getRepositoryFilter('snes'),'all');
  assert.equal(h.getRepositoryOptions('psp',[]).at(-1).id,'psn');
  assert.equal(h.matchesRepository('psp',{_sourceId:'cso'}),false);
  assert.equal(h.matchesRepository('psp',{_sourceId:'psn'}),true);
  stop();h.setRepositoryFilter('psp','all');assert.equal(events.length,1);
});
test('options come from the complete unfiltered catalog and deduplicate repository identities',()=>{
  const h=harness(), options=h.getRepositoryOptions('snes',[{}, {}, {_sourceId:'custom',_sourceLabel:'Meu servidor'}, {_sourceId:'custom',_sourceLabel:'Meu servidor'}]);
  assert.deepEqual(Array.from(options,x=>[x.id,x.label]),[['all','Todos'],['bundled','Integrado'],['custom','Meu servidor']]);
  assert.equal(h.matchesRepository('snes',{}),true);
});
test('restricted Archive entries are stopped before queue creation or URL resolution',async()=>{
  let enqueues=0; const notices=[];
  const ctx=vm.createContext({document:{readyState:'loading',addEventListener(){}},enqueueDownload(){enqueues++;},notices,console});
  vm.runInContext(read('main.js')+';showToast=(text)=>notices.push(text);this.download=downloadGame;',ctx);
  await ctx.download('psx',{_downloadBlockedReason:'Acesso restrito'});
  assert.equal(enqueues,0);assert.deepEqual(notices,['Acesso restrito']);
});

test('changing consoles clears previous repository games before asynchronous loading',async()=>{
  const views=[];let deliver;
  const ctx=vm.createContext({document:{readyState:'loading',addEventListener(){},getElementById(){return null;}},console,
    setStorageConsole(){},setMobileData(data){views.push(data);},setTvData(data){views.push(data);},
    loadConsoleArt:()=>Promise.resolve(),loadConsoleGamesProgressive:(id,cb)=>{deliver=cb;return new Promise(()=>{});},
    refreshMobileCatalog(){},isSidebarOpen:()=>false,
  });
  vm.runInContext(read('main.js')+`;currentGames=[{_sourceId:'old'}];this.select=selectConsole;this.current=()=>currentGames;`,ctx);
  const pending=ctx.select('psp');
  assert.equal(ctx.current().length,0);
  assert.equal(views.length,2);assert.ok(views.every(v=>v.games.length===0&&v.loading));
  deliver({games:[],loadingSources:false});await pending;
});
