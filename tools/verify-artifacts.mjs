import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {root,artifacts} from './build.mjs';
const listing=file=>execFileSync('jar',['--list','--file',file],{encoding:'utf8',windowsHide:true}).split(/\r?\n/);
let plugin=listing(artifacts.plugin),bundle=listing(artifacts.bundle),dp=listing(artifacts.datapack),rp=listing(artifacts.resourcepack);
assert(plugin.includes('com/urlcustomdiscs/workshop/DiscWorkshop.class'));
assert(plugin.includes('base-pack.zip')&&plugin.includes('META-INF/LICENSE.md'));
assert(!plugin.some(name=>/Fixture|OfflineChecks|WorkshopChecks|OfficialRspmChecks/.test(name)),'Release must exclude test classes');
assert(dp.includes('data/discworkshop/recipe/empty_disc.json')&&dp.includes('data/discworkshop/recipe/disc_burner.json'));
assert(bundle.includes('plugins/'+path.basename(artifacts.plugin))&&bundle.includes('datapacks/'+path.basename(artifacts.datapack)));
assert.equal(bundle.filter(name=>name.startsWith('plugins/')&&name.endsWith('.jar')).length,1,'Bundle must not contain an older duplicate plugin JAR');
assert.equal(bundle.filter(name=>name.startsWith('datapacks/')&&name.endsWith('.zip')).length,1,'Bundle must not contain older duplicate datapacks');
assert(bundle.includes('README.md')&&bundle.includes('validation/STATUS.md')&&bundle.includes('COOKIE_SETUP.md'));
for(const file of ['textures/item/empty_disc.png','textures/item/recorded_disc.png','textures/block/disc_burner_front.png','models/block/disc_burner.json'])assert(rp.includes('assets/discworkshop/'+file),'Resource pack must include '+file);
assert(!rp.some(name=>name.startsWith('assets/minecraft/')),'Custom visual pack must not override vanilla assets');
for(const file of rp.filter(name=>name.endsWith('.png'))){
  const data=fs.readFileSync(path.join(root,'resourcepack',file));
  assert.equal(data.readUInt32BE(16),16,file+' width must be 16');assert.equal(data.readUInt32BE(20),16,file+' height must be 16');
}
const model=JSON.parse(fs.readFileSync(path.join(root,'resourcepack/assets/discworkshop/models/block/disc_burner.json'),'utf8'));
assert(Object.values(model.textures).every(texture=>texture.startsWith('discworkshop:')),'All bench faces must use original wood/echo textures');
assert.equal(model.ambientocclusion,false);
for(let stage=0;stage<10;stage++)assert(rp.includes(`assets/discworkshop/items/bench_cracks_${stage}.json`));
const unlock=name=>JSON.parse(fs.readFileSync(path.join(root,`datapack/data/discworkshop/advancement/recipes/${name}.json`),'utf8'));
const discUnlock=unlock('empty_disc'),benchUnlock=unlock('disc_burner');
assert.deepEqual(discUnlock.requirements,[['has_resin','has_custom_disc']]);
assert.equal(discUnlock.criteria.has_custom_disc.conditions.items[0].predicates['minecraft:custom_data'].PublicBukkitValues['urlcustomdiscs:kind'],'disc');
assert.deepEqual(benchUnlock.requirements,[['has_echo_shard','has_jukebox']]);
assert.equal(benchUnlock.criteria.has_jukebox.conditions.items[0].items,'minecraft:jukebox');
for(let [recipe,pattern] of [['empty_disc',['RRR','NGN','XXX']],['disc_burner',[' E ','EJE',' E ']]]){
  let value=JSON.parse(fs.readFileSync(path.join(root,`datapack/data/discworkshop/recipe/${recipe}.json`),'utf8'));
  assert.deepEqual(value.pattern,pattern);assert(value.result.components['minecraft:custom_data'].PublicBukkitValues['urlcustomdiscs:kind']);
}
let report=Object.fromEntries(Object.entries(artifacts).map(([kind,file])=>[kind,{filename:path.basename(file),bytes:fs.statSync(file).size,sha256:createHash('sha256').update(fs.readFileSync(file)).digest('hex')}]));
fs.writeFileSync(path.join(root,'validation/artifacts.json'),JSON.stringify(report,null,2));console.log('Artifact structure, recipes, attribution, and test-class exclusion passed.');
