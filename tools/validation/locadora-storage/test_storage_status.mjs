import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source=fs.readFileSync(new URL('../../../lemuroid-app/src/main/assets/locadoura/js/storage-status.js',import.meta.url),'utf8').replace(/^import[^\n]+\n/gm,'').replace(/export /g,'');
function harness(native) {
 const element={children:[],dataset:{},textContent:'',appendChild(n){this.children.push(n)},replaceChildren(){this.children=[]}};
 const document={hidden:false,getElementById:()=>element,createElement:()=>({}),addEventListener(){}};
 const context=vm.createContext({document,window:{Capacitor:{Plugins:{LocadouraNative:native}},addEventListener(){}},getSettings:()=>({}),formatBytes:n=>String(n),setInterval(){}});
 vm.runInContext(source+';this.api={refreshStorageStatus,setStorageConsole}',context);
 return {api:context.api,element,document};
}
const volume=(key,free=20)=>({known:true,volumeKey:key,usedBytes:80,availableBytes:free,totalBytes:100,label:key});
test('internal and USB storage show distinct actual available bytes',async()=>{
 const h=harness({getStorageInfo:async()=>({device:volume('internal',40),destination:volume('USB',5)})});
 await h.api.refreshStorageStatus();
 assert.match(h.element.children[0].textContent,/40 livres/);
 assert.match(h.element.children[1].textContent,/5 livres/);
 assert.equal(h.element.children[1].title,'USB');
});
test('same filesystem is displayed once rather than counted twice',async()=>{
 const h=harness({getStorageInfo:async()=>({device:volume('same'),destination:volume('same')})});
 await h.api.refreshStorageStatus();assert.equal(h.element.children.length,1);
});
test('unknown provider never displays internal free space as destination capacity',async()=>{
 const h=harness({getStorageInfo:async()=>({device:volume('internal'),destination:{known:false,label:'cloud'}})});
 await h.api.refreshStorageStatus();assert.match(h.element.children[1].textContent,/espaço não informado/);
 assert.equal(h.element.dataset.known,'false');
});
test('a stale console request cannot overwrite the currently selected destination',async()=>{
 let resolveFirst;const calls=[];
 const h=harness({getStorageInfo:opts=>{calls.push(opts.consoleId);return calls.length===1?new Promise(r=>resolveFirst=r):Promise.resolve({device:volume('internal'),destination:volume('USB',7)})}});
 const first=h.api.refreshStorageStatus();h.api.setStorageConsole('psp');
 resolveFirst({device:volume('old'),destination:volume('old')});await first;await new Promise(r=>setImmediate(r));
 assert.deepEqual(calls,['snes','psp']);assert.match(h.element.children[1].textContent,/Destino PSP/);assert.match(h.element.children[1].textContent,/7 livres/);
});
test('background polling performs no native storage queries',async()=>{
 let calls=0;const h=harness({getStorageInfo:async()=>{calls++;return {}}});h.document.hidden=true;
 await h.api.refreshStorageStatus();assert.equal(calls,0);
});
