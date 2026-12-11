import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {gunzipSync} from 'node:zlib';
import {createHash} from 'node:crypto';

const root = new URL('../../../lemuroid-app/src/main/assets/game-media-index/',import.meta.url);
const manifest = JSON.parse(fs.readFileSync(new URL('manifest.json',root),'utf8'));

test('all 11 pinned names-only snapshots are complete, bounded and byte-exact',()=>{
  assert.equal(manifest.indexes.length,11);
  let names=0, packed=0;
  for(const record of manifest.indexes){
    assert.equal(record.truncated,false);
    assert.ok(record.file.endsWith('.idx'), 'opaque extension prevents AAPT transparent gzip unpacking');
    assert.match(record.sha,/^[0-9a-f]{40}$/);
    const bytes=fs.readFileSync(new URL(record.file,root));
    assert.equal(createHash('sha256').update(bytes).digest('hex'),record.packedSha256);
    assert.equal(bytes.length,record.packedBytes);
    const plain=gunzipSync(bytes); assert.equal(plain.length,record.unpackedBytes);
    assert.ok(plain.length < 2*1024*1024);
    const files=plain.toString('utf8').trimEnd().split('\n');
    assert.equal(files.length,record.pngCount);
    assert.equal(new Set(files).size,files.length);
    for(const file of files) assert.ok(file.endsWith('.png') && !/[\\/\n\r]/.test(file));
    names+=files.length; packed+=bytes.length;
  }
  assert.equal(names,17778); assert.equal(packed,154822);
});

test('PlayStation, DOS and systems missing bundled Locadora art have independent indexes',()=>{
  const repos=new Set(manifest.indexes.map(record=>record.repo));
  for(const repo of ['Sony_-_PlayStation','DOS','Sega_-_Game_Gear','Sega_-_Mega-CD_-_Sega_CD',
      'SNK_-_Neo_Geo_Pocket','SNK_-_Neo_Geo_Pocket_Color','Bandai_-_WonderSwan',
      'Bandai_-_WonderSwan_Color','Atari_-_7800','Atari_-_Lynx','NEC_-_PC_Engine_-_TurboGrafx_16']) assert.ok(repos.has(repo));
});
