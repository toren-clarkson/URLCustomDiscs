import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {spawnSync} from 'node:child_process';

export const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
export const version='3.0.3';
export const serverRoot=process.env.WORKSHOP_PAPER_HOME || path.join(root,'../corrupted-overworld/.cache/test-server');
export const artifacts={plugin:path.join(root,`dist/plugin/26.3/paper/URLCustomDiscs-Workshop-${version}-paper-26.3.jar`),datapack:path.join(root,`dist/datapack/26.3/DiscWorkshop-${version}-datapack-26.3.zip`),resourcepack:path.join(root,`dist/resourcepack/26.3/DiscWorkshop-${version}-assets-26.3.zip`),bundle:path.join(root,`dist/bundles/26.3/paper/DiscWorkshop-${version}-paper-26.3.zip`)};
function organizeDist(){
  const dist=path.join(root,'dist');fs.mkdirSync(dist,{recursive:true});
  const folders=[dist,...new Set(Object.values(artifacts).map(file=>path.dirname(file)))];
  for(const folder of folders)if(fs.existsSync(folder))for(const entry of fs.readdirSync(folder,{withFileTypes:true})){
    if(!entry.isFile()||!/^((URLCustomDiscs-Workshop)|(DiscWorkshop))-/.test(entry.name))continue;
    const match=entry.name.match(/-(\d+\.\d+\.\d+)-(paper|assets|datapack)-/);if(!match||match[1]===version)continue;
    const kind=entry.name.startsWith('URLCustomDiscs')?'plugin':match[2]==='assets'?'resourcepack':match[2]==='datapack'?'datapack':'bundle';
    const source=path.resolve(folder,entry.name),target=path.resolve(dist,'archive',match[1],kind,entry.name);
    for(const candidate of [source,target]){const relative=path.relative(dist,candidate);if(relative.startsWith('..')||path.isAbsolute(relative))throw Error('Unsafe dist archive path');}
    fs.mkdirSync(path.dirname(target),{recursive:true});
    if(fs.existsSync(target)){if(!fs.readFileSync(target).equals(fs.readFileSync(source)))throw Error('Conflicting archived artifact: '+target);fs.unlinkSync(source);}else fs.renameSync(source,target);
  }
  fs.writeFileSync(path.join(dist,'README.md'),'# Disc Workshop distributions\n\nCurrent release: '+version+' (Paper 26.3).\n\n- `plugin/26.3/paper/`: install this JAR in the server plugins folder.\n- `datapack/26.3/`: install this ZIP in the world datapacks folder.\n- `resourcepack/26.3/`: standalone visual assets; the plugin already contributes them to RSPM automatically.\n- `bundles/26.3/paper/`: plugin + datapack + instructions.\n- `archive/<version>/`: preserved older builds.\n\nKeep the official ResourcePackManager installed. Replace the older workshop JAR when upgrading; preserve the URLCustomDiscs data folder and cookies.\n');
}
export function files(dir,suffix=''){return fs.readdirSync(dir,{withFileTypes:true}).flatMap(e=>e.isDirectory()?files(path.join(dir,e.name),suffix):e.name.endsWith(suffix)?[path.join(dir,e.name)]:[]);}
export function run(command,args){let r=spawnSync(command,args,{stdio:'inherit',windowsHide:true});if(r.error)throw r.error;if(r.status!==0)throw Error(command+' failed: '+r.status);}
export function compile(sources,out,extra=[]){
  fs.mkdirSync(out,{recursive:true});let libs=files(path.join(serverRoot,'libraries'),'.jar');
  if(!libs.some(p=>p.includes('paper-api-26.3')))throw Error('WORKSHOP_PAPER_HOME must point to an extracted Paper 26.3 server.');
  let cp=[...libs,...files(path.join(serverRoot,'versions'),'.jar'),...extra].join(path.delimiter);
  let args=path.join(root,'.cache',path.basename(out)+'.args');fs.mkdirSync(path.dirname(args),{recursive:true});
  fs.writeFileSync(args,['-encoding','UTF-8','--release','25','-classpath',JSON.stringify(cp.replaceAll('\\','/')),'-d',JSON.stringify(out.replaceAll('\\','/')),...sources.map(p=>JSON.stringify(p.replaceAll('\\','/')))].join('\n'));
  run(process.env.WORKSHOP_JAVAC || 'javac',['@'+args]);
}
export function zip(source,destination){fs.mkdirSync(path.dirname(destination),{recursive:true});run('jar',['--create','--no-manifest','--file',destination,'-C',source,'.']);}
function json(file,value){fs.mkdirSync(path.dirname(file),{recursive:true});fs.writeFileSync(file,JSON.stringify(value,null,2)+'\n');}
function component(kind,name,model){return {'minecraft:item_name':{text:name,color:'aqua',italic:false},'minecraft:item_model':'discworkshop:'+model,'minecraft:custom_data':{PublicBukkitValues:{'urlcustomdiscs:kind':kind}},...(kind==='disc'?{'minecraft:max_stack_size':1}:{}),'minecraft:lore':[{text:kind==='disc'?'Choose a song at a disc burner':'Place and right-click to open the music bench',color:'gray',italic:false}]};}
export function prepareAssets(){
  let dp=path.join(root,'datapack'),rp=path.join(root,'resourcepack');
  json(path.join(dp,'pack.mcmeta'),{pack:{min_format:[121,0],max_format:[121,0],description:'Disc Workshop survival crafting | Requires URLCustomDiscs Workshop + ResourcePackManager'}});
  json(path.join(dp,'data/discworkshop/recipe/empty_disc.json'),{type:'minecraft:crafting_shaped',category:'misc',pattern:['RRR','NGN','XXX'],key:{R:'minecraft:resin_clump',N:'minecraft:gold_nugget',G:'minecraft:gold_ingot',X:'minecraft:glass'},result:{id:'minecraft:music_disc_13',count:1,components:component('disc','Empty Music Disc','empty_disc')}});
  json(path.join(dp,'data/discworkshop/recipe/disc_burner.json'),{type:'minecraft:crafting_shaped',category:'misc',pattern:[' E ','EJE',' E '],key:{E:'minecraft:echo_shard',J:'minecraft:jukebox'},result:{id:'minecraft:jukebox',count:1,components:component('burner','Disc Burner','disc_burner')}});
  const acquired=predicate=>({trigger:'minecraft:inventory_changed',conditions:{items:[predicate]}});
  for(const [recipe,criteria] of [
    ['empty_disc',{has_resin:acquired({items:'minecraft:resin_clump'}),has_custom_disc:acquired({items:'minecraft:music_disc_13',predicates:{'minecraft:custom_data':{PublicBukkitValues:{'urlcustomdiscs:kind':'disc'}}}})}],
    ['disc_burner',{has_echo_shard:acquired({items:'minecraft:echo_shard'}),has_jukebox:acquired({items:'minecraft:jukebox'})}]
  ])json(path.join(dp,`data/discworkshop/advancement/recipes/${recipe}.json`),{criteria,requirements:[Object.keys(criteria)],rewards:{recipes:['discworkshop:'+recipe]}});
  json(path.join(rp,'pack.mcmeta'),{pack:{min_format:[97,1],max_format:[97,1],description:'Disc Workshop assets | Automatically contributed to ResourcePackManager'}});
  for(let name of ['empty_disc','recorded_disc']){
    json(path.join(rp,`assets/discworkshop/items/${name}.json`),{model:{type:'minecraft:model',model:'discworkshop:item/'+name}});
    json(path.join(rp,`assets/discworkshop/models/item/${name}.json`),{parent:'minecraft:item/generated',textures:{layer0:'discworkshop:item/'+name}});
    if(!fs.existsSync(path.join(rp,`assets/discworkshop/textures/item/${name}.png`)))throw Error('Missing disc texture: '+name);
  }
  json(path.join(rp,'assets/discworkshop/items/disc_burner.json'),{model:{type:'minecraft:model',model:'discworkshop:block/disc_burner'}});
  const faces={north:{uv:[0,0,16,16],texture:'#front'},south:{uv:[0,0,16,16],texture:'#side'},east:{uv:[0,0,16,16],texture:'#side'},west:{uv:[0,0,16,16],texture:'#side'},up:{uv:[0,0,16,16],texture:'#top'},down:{uv:[0,0,16,16],texture:'#side'}};
  json(path.join(rp,'assets/discworkshop/models/block/disc_burner.json'),{parent:'minecraft:block/block',ambientocclusion:false,textures:{front:'discworkshop:block/disc_burner_front',side:'discworkshop:block/disc_burner_side',top:'discworkshop:block/disc_burner_top',back:'discworkshop:block/disc_burner_back',particle:'discworkshop:block/disc_burner_front'},elements:[{from:[0,0,0],to:[16,16,16],shade:false,faces:{...faces,south:{...faces.south,texture:'#back'},down:{...faces.down,texture:'#back'}}}]});
  for(let stage=0;stage<10;stage++){
    json(path.join(rp,`assets/discworkshop/items/bench_cracks_${stage}.json`),{model:{type:'minecraft:model',model:`discworkshop:block/bench_cracks_${stage}`}});
    json(path.join(rp,`assets/discworkshop/models/block/bench_cracks_${stage}.json`),{ambientocclusion:false,textures:{cracks:`minecraft:block/destroy_stage_${stage}`},elements:[{from:[0,0,0],to:[16,16,16],shade:false,faces:Object.fromEntries(Object.keys(faces).map(face=>[face,{uv:[0,0,16,16],texture:'#cracks'}]))}]});
  }
  for(const file of files(path.join(rp,'assets/discworkshop/textures'),'.png'))json(file+'.mcmeta',{texture:{blur:false}});
  zip(dp,artifacts.datapack);zip(rp,artifacts.resourcepack);
  fs.mkdirSync(path.join(root,'.cache/generated'),{recursive:true});fs.copyFileSync(artifacts.resourcepack,path.join(root,'.cache/generated/base-pack.zip'));
}
export function build(){
  organizeDist();
  prepareAssets();
  let classes=path.join(root,'.cache/classes');
  // This deletion target is fixed and checked to remain inside this project's cache.
  if(path.resolve(classes)!==path.resolve(root,'.cache/classes'))throw Error('Unsafe classes path');
  fs.rmSync(classes,{recursive:true,force:true});
  compile(files(path.join(root,'src/main/java'),'.java'),classes);
  fs.cpSync(path.join(root,'src/main/resources'),classes,{recursive:true});fs.copyFileSync(artifacts.resourcepack,path.join(classes,'base-pack.zip'));
  fs.mkdirSync(path.join(classes,'META-INF'),{recursive:true});fs.copyFileSync(path.join(root,'LICENSE.md'),path.join(classes,'META-INF/LICENSE.md'));fs.copyFileSync(path.join(root,'UPSTREAM.md'),path.join(classes,'META-INF/NOTICE.md'));
  zip(classes,artifacts.plugin);
  let stage=path.join(root,'.cache/bundle');
  if(fs.existsSync(stage)){
    const expected=path.join(fs.realpathSync(root),'.cache','bundle');
    if(fs.realpathSync(stage).toLowerCase()!==expected.toLowerCase())throw Error('Unsafe bundle staging path');
    fs.rmSync(stage,{recursive:true,force:true});
  }
  fs.mkdirSync(path.join(stage,'plugins'),{recursive:true});fs.mkdirSync(path.join(stage,'datapacks'),{recursive:true});
  fs.copyFileSync(artifacts.plugin,path.join(stage,'plugins',path.basename(artifacts.plugin)));fs.copyFileSync(artifacts.datapack,path.join(stage,'datapacks',path.basename(artifacts.datapack)));
  for(let name of ['README.md','LICENSE.md','UPSTREAM.md','COOKIE_SETUP.md','CHANGELOG.md'])if(fs.existsSync(path.join(root,name)))fs.copyFileSync(path.join(root,name),path.join(stage,name));
  const oldArtifactReport=path.join(stage,'validation/artifacts.json');if(fs.existsSync(oldArtifactReport))fs.unlinkSync(oldArtifactReport);
  if(fs.existsSync(path.join(root,'validation')))fs.cpSync(path.join(root,'validation'),path.join(stage,'validation'),{recursive:true,filter:source=>path.basename(source)!=='artifacts.json'});
  zip(stage,artifacts.bundle);console.log('BUILD OK',artifacts);
}
if(process.argv[1]&&path.resolve(process.argv[1])===fileURLToPath(import.meta.url)){if(process.argv.includes('--assets-only'))prepareAssets();else build();}
