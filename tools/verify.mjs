import fs from 'node:fs';
import path from 'node:path';
import {spawn} from 'node:child_process';
import {root,serverRoot,compile,zip,artifacts,files,run} from './build.mjs';

const work=path.join(root,'.cache/test-server');fs.mkdirSync(path.join(work,'plugins'),{recursive:true});
for(let dir of ['libraries','versions','cache'])if(!fs.existsSync(path.join(work,dir))){try{fs.symlinkSync(path.join(serverRoot,dir),path.join(work,dir),'junction');}catch{fs.cpSync(path.join(serverRoot,dir),path.join(work,dir),{recursive:true});}}
const rpm=path.join(root,'.cache/rspm-fixture');compile(files(path.join(root,'tests/rspm'),'.java'),rpm);
fs.writeFileSync(path.join(rpm,'plugin.yml'),"name: ResourcePackManager\nversion: fixture-2.4.14\nmain: ResourcePackManagerFixture\napi-version: '26.3'\n");
zip(rpm,path.join(work,'plugins/ResourcePackManagerFixture.jar'));
const checks=path.join(root,'.cache/check-classes');compile([path.join(root,'tests/WorkshopChecks.java'),path.join(root,'tests/FixtureRunner.java')],checks,[artifacts.plugin]);
const fixture=path.join(root,'.cache/runner');fs.mkdirSync(fixture,{recursive:true});fs.copyFileSync(path.join(checks,'FixtureRunner.class'),path.join(fixture,'FixtureRunner.class'));
fs.writeFileSync(path.join(fixture,'plugin.yml'),"name: WorkshopChecks\nversion: '1'\nmain: FixtureRunner\napi-version: '26.3'\ndepend: [URLCustomDiscs]\ncommands:\n  swtest:\n    permission: swfixture.admin\npermissions:\n  swfixture.admin:\n    default: op\n");
zip(fixture,path.join(work,'plugins/WorkshopChecks.jar'));
const plugin=path.join(work,'plugins/URLCustomDiscs.jar');fs.copyFileSync(artifacts.plugin,plugin);run('jar',['--update','--file',plugin,'-C',checks,'com']);
fs.mkdirSync(path.join(work,'world/datapacks'),{recursive:true});fs.copyFileSync(artifacts.datapack,path.join(work,'world/datapacks/disc-workshop.zip'));
fs.copyFileSync(path.join(serverRoot,'eula.txt'),path.join(work,'eula.txt'));
fs.writeFileSync(path.join(work,'server.properties'),'server-ip=127.0.0.1\nserver-port=25645\nonline-mode=false\nwhite-list=false\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\nlevel-type=minecraft:flat\ngenerator-settings={"layers":[{"block":"minecraft:bedrock","height":1}],"biome":"minecraft:plains"}\nmax-tick-time=120000\npause-when-empty-seconds=-1\nallow-nether=false\n');
fs.writeFileSync(path.join(work,'bukkit.yml'),'settings:\n  allow-end: false\n');
let config=fs.readFileSync(path.join(root,'src/main/resources/config.yml'),'utf8').replace('edit-cooldown-seconds: 600','edit-cooldown-seconds: 0').replace('retry-delay-seconds: 10','retry-delay-seconds: 0');
const tools=path.join(root,'../Custom music discs/.cache/server-v11/plugins/CustomMusicDiscs/tools');
let paths={'yt-dlp':'windows-x64-2026.10.26/yt-dlp.exe',ffmpeg:'windows-x64-b6.1.1/ffmpeg.exe',ffprobe:'windows-x64-b6.1.1/ffprobe.exe',deno:'windows-x64-v2.9.8/deno.exe'};
for(let [name,relative] of Object.entries(paths)){
  let tool=process.env['WORKSHOP_'+name.toUpperCase().replaceAll('-','_')]||path.join(tools,relative);
  if(!fs.existsSync(tool))throw Error('Set WORKSHOP_'+name.toUpperCase().replaceAll('-','_')+' to the local test executable. Tests do not download binaries.');
  config=config.replace(name+': auto',name+": '"+tool.replaceAll('\\','/')+"'");
}
const data=path.join(work,'plugins/URLCustomDiscs');fs.mkdirSync(data,{recursive:true});fs.writeFileSync(path.join(data,'config.yml'),config);
let results=[];const sleep=ms=>new Promise(resolve=>setTimeout(resolve,ms));
for(let phase of [1,2]){
  let pause=path.join(work,'plugins/ResourcePackManager/pause');if(fs.existsSync(pause))fs.unlinkSync(pause);
  const log=fs.createWriteStream(path.join(root,`.cache/server-${phase}.log`));let output='',waiters=[];
  let paper=process.env.WORKSHOP_PAPER_JAR||path.join(root,'../Custom music discs/.cache/paper-26.3-244.jar');
  const proc=spawn(process.env.WORKSHOP_JAVA||'java',['-Xms256M','-Xmx1536M','-Dterminal.jline=false','-Dterminal.ansi=false','-jar',paper,'nogui'],{cwd:work,windowsHide:true,stdio:['pipe','pipe','pipe']});
  function receive(chunk){let text=chunk.toString();output+=text;log.write(text);for(let line of text.split('\n'))if(/SWTEST|ERROR|Done \(|Disc Workshop/.test(line))console.log(line.trim());for(let w of [...waiters])if(output.includes(w.marker)){clearTimeout(w.timer);waiters.splice(waiters.indexOf(w),1);w.resolve();}}
  proc.stdout.on('data',receive);proc.stderr.on('data',receive);proc.on('error',e=>{for(let w of waiters)w.reject(e);});
  proc.on('exit',code=>{for(let w of waiters){clearTimeout(w.timer);w.reject(Error('Paper exited: '+code));}waiters=[];});
  function wait(marker,timeout=120000){if(output.includes(marker))return Promise.resolve();return new Promise((resolve,reject)=>{let w={marker,resolve,reject,timer:setTimeout(()=>reject(Error('Timeout waiting for '+marker)),timeout)};waiters.push(w);});}
  async function test(name,delay=350){await sleep(delay);proc.stdin.write('swtest '+name+'\n');await Promise.race([wait('SWTEST PASS '+name),wait('SWTEST FAIL '+name).then(()=>{throw Error('Failed '+name);})]);results.push({phase,test:name,status:'PASS'});fs.mkdirSync(path.join(root,'validation'),{recursive:true});fs.writeFileSync(path.join(root,'validation/results.json'),JSON.stringify({dependency:'Local RSPM API/watch/broadcast fixture; see official-rspm-results.json for separate official-binary checks',paper:'26.3 build 244',results},null,2));}
  try{
    await wait('Done (',180000);
    if(phase===1){
      await test('setup',1500);await test('initial_ack',1000);await test('recipe');await test('store');await test('urls');
      await test('create');await test('created',5000);await test('burn');await test('unburn');await test('play');
      await test('edit');await test('edited',5000);await test('manual');await test('manual_ack',1000);
      await test('create_second');await test('second_created',5000);await test('delete');await test('expire');await test('other_pack');await test('other_ack',1500);
      fs.writeFileSync(pause,'paused for crash recovery fixture');await test('recovery_prepare');
    }else await test('restart',1000);
  }finally{
    if(proc.exitCode===null){proc.stdin.write('stop\n');await Promise.race([new Promise(resolve=>proc.once('exit',resolve)),sleep(45000).then(()=>{if(proc.exitCode===null)proc.kill();})]);}
    for(let w of waiters)clearTimeout(w.timer);waiters=[];log.end();
  }
  if(output.includes('Could not pass event'))throw Error('Paper reported an event error; inspect server log.');
}
console.log('All workshop fixture integration checks passed. The official RSPM binary still requires verification.');
