package com.urlcustomdiscs.workshop;

import io.netty.channel.embedded.EmbeddedChannel;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/** Runs without a Minecraft server, socket listener, or external downloads. */
public final class OfflineChecks {
    static int assertions;
    static final List<String> results=new ArrayList<>();
    static Path work;
    static String ffmpeg,ffprobe;
    static void check(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
    interface Checked {void run()throws Exception;}
    static void group(String name,Checked body)throws Exception{int before=assertions;body.run();results.add(name+": "+(assertions-before)+" assertions passed");System.out.println("PASS "+results.getLast());}
    static boolean fails(Checked body){try{body.run();return false;}catch(Exception e){return true;}}
    static WorkshopConfig config(long cooldown,int slots,long expiration){YamlConfiguration c=new YamlConfiguration();c.set("library.edit-cooldown-seconds",cooldown);c.set("library.slots-per-player",slots);c.set("library.expire-after-seconds",expiration);return new WorkshopConfig(c);}
    static LibraryStore.Song song(String id,UUID owner,int slot,long created){return new LibraryStore.Song(id,"Test tone",60,owner.toString(),slot,"https://example.org/tone.ogg",created,0);}
    static String id(){return UUID.randomUUID().toString();}
    static void storeTests()throws Exception {
        Path folder=Files.createTempDirectory(work,"library-");WorkshopConfig config=config(600,2,86400);LibraryStore store=new LibraryStore(folder,config);
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();long now=System.currentTimeMillis();String first=id(),second=id();
        check(store.songs().isEmpty()&&store.account(a,"A").slots().size()==2,"Default empty library has two slots");
        store.commit(a,"A",0,"",song(first,a,0,now),now);
        check(store.song(first)!=null&&first.equals(store.slot(a,0)),"Commit owns a permanent identity");
        check(fails(()->store.checkImport(a,1,now+1000)),"Cooldown applies across slots");
        check(fails(()->store.checkImport(a,2,now+700000)),"Quota rejects extra slot");
        check(fails(()->store.delete(b,first,null)),"Other owner cannot delete song");
        check(fails(()->store.commit(a,"A",0,"changed",song(second,a,0,now),now+700000)),"Stale edit cannot replace current slot");
        store.commit(a,"A",0,first,song(second,a,0,now+700000),now+700000);
        check(store.song(first)==null&&store.song(second)!=null,"Editing invalidates previous identity");
        check(store.notifyMissing(b,"B",second),"Missing song notifies once");check(!store.notifyMissing(b,"B",second),"Missing song does not notify again");
        store.toggle(b,"B");LibraryStore loaded=new LibraryStore(folder,config);
        check(!loaded.autoUpdate(b)&&loaded.waitMillis(a,now+701000)>0,"Preference and cooldown survive reload");
        check(!loaded.notifyMissing(b,"B",second),"Notification suppression survives reload");
        check(fails(()->loaded.songs().put("forged",song(id(),a,0,now))),"Published map cannot be mutated");
        loaded.delete(a,second,"Expired unused song");check(loaded.slot(a,0).isEmpty()&&loaded.song(second)==null,"Delete frees song slot");
        check(loaded.takeNotices(a,"A").size()==1&&loaded.takeNotices(a,"A").isEmpty(),"Expiration notices deliver once");
        check(loaded.waitMillis(a,now+701000)>0,"Deleting does not bypass edit cooldown");
        String third=id();loaded.commit(a,"A",1,"",song(third,a,1,now+1400000),now+1400000);
        LibraryStore reduced=new LibraryStore(folder,config(0,1,86400));check(reduced.song(third)!=null,"Quota reduction preserves existing song");
        check(fails(()->reduced.checkImport(a,1,now+1400001)),"Reduced extra slot cannot import");reduced.delete(a,third,null);check(reduced.slot(a,1).isEmpty(),"Reduced extra slot can be deleted");
        Files.writeString(folder.resolve("library.json"),"invalid JSON");check(fails(()->new LibraryStore(folder,config)),"Corrupt state stops startup");
    }
    static void failureTests()throws Exception {
        Path folder=Files.createTempDirectory(work,"atomic-");LibraryStore store=new LibraryStore(folder,config(0,2,86400));UUID a=UUID.randomUUID();long now=System.currentTimeMillis();String first=id();
        store.commit(a,"A",0,"",song(first,a,0,now),now);Path file=folder.resolve("library.json"),backup=folder.resolve("previous.json");Files.move(file,backup);Files.createDirectory(file);Files.writeString(file.resolve("blocker"),"cannot replace nonempty directory");
        String replacement=id();check(fails(()->store.commit(a,"A",0,first,song(replacement,a,0,now),now)),"Disk write failure rejects edit");
        check(store.song(first)!=null&&store.song(replacement)==null&&store.slot(a,0).equals(first),"Disk failure preserves live state");
        Files.delete(file.resolve("blocker"));Files.delete(file);Files.move(backup,file);LibraryStore restored=new LibraryStore(folder,config(0,2,86400));check(restored.song(first)!=null,"Previous disk state remains recoverable");
    }
    static void expirationTests()throws Exception {
        Path folder=Files.createTempDirectory(work,"expiry-");LibraryStore store=new LibraryStore(folder,config(0,2,86400));UUID a=UUID.randomUUID();long now=System.currentTimeMillis();String old=id(),recent=id();
        store.commit(a,"A",0,"",song(old,a,0,now-90_000_000),now-90_000_000);store.commit(a,"A",1,"",song(recent,a,1,now),now);
        check(store.expired(now).size()==1&&store.expired(now).getFirst().id().equals(old),"Never-played songs age from creation");
        store.played(old,now-1000);check(store.expired(now).isEmpty(),"Playback refreshes inactivity timer");
        check(new LibraryStore(folder,config(0,2,86400)).expired(now+90_000_000).size()==2,"Downtime counts toward persisted expiration");
        check(new LibraryStore(folder,config(0,2,0)).expired(now+90_000_000).isEmpty(),"Zero disables expiration");
    }
    static void sourceTests()throws Exception {
        var reported=AudioSource.parse("https://music.youtube.com/watch?v=N688rGwaF2s&list=LM");
        check(reported.youtube().equals("N688rGwaF2s")&&reported.url().equals("https://www.youtube.com/watch?v=N688rGwaF2s"),"Reported YouTube Music URL removes liked-playlist parameter");
        for(String url:List.of("https://youtu.be/jNQXAC9IVRw","https://youtube.com/watch?v=jNQXAC9IVRw&list=abc","https://music.youtube.com/watch?v=jNQXAC9IVRw","https://youtube.com/shorts/jNQXAC9IVRw","https://youtube.com/embed/jNQXAC9IVRw"))check("jNQXAC9IVRw".equals(AudioSource.parse(url).youtube()),"Valid single-video link");
        check(AudioSource.parse("https://example.org/a.mp3?download=1").youtube()==null,"Direct audio URL accepted");
        for(String url:List.of("file:///etc/passwd","C:/private.wav","https://user:password@example.com/song","https://example.com:8080/song","https://youtube.com/playlist?list=abc","https://youtu.be/invalid","https://example.com/a\n/customdisc give"))check(fails(()->AudioSource.parse(url)),"Reject invalid audio input");
        for(String host:List.of("http://127.0.0.1/a","http://[::1]/a","http://169.254.169.254/a","http://10.0.0.1/a","http://192.168.1.2/a","http://172.16.1.1/a","http://100.64.0.1/a","http://[fc00::1]/a"))check(fails(()->AudioSource.publicHost(java.net.URI.create(host))),"Private host rejected");
        check(AudioImporter.failure("HTTP Error 403 Forbidden",false,"audio download",1).getMessage().contains("DOWNLOAD_FORBIDDEN"),"Downloader error classification keeps raw output private");
    }
    static void youtubeRetryTests()throws Exception {
        Path folder=Files.createTempDirectory(work,"youtube-retry-");Path cookie=folder.resolve("synthetic-cookies.txt");Files.writeString(cookie,"SYNTHETIC PRIVATE MARKER");
        var failures=new ArrayList<AudioImporter.AttemptReport>();AtomicInteger calls=new AtomicInteger();List<String> progress=new ArrayList<>();
        var result=AudioImporter.formatFallback(folder,cookie,progress::add,(directory,authentication)->{
            if(calls.incrementAndGet()==1){check(authentication.equals(cookie),"First attempt uses the selected cookie snapshot");throw AudioImporter.failure("WARNING: n challenge solving failed; ERROR: Requested format is not available; Cookie: SYNTHETIC PRIVATE MARKER",true,"YouTube metadata",1);}
            check(authentication==null,"Single fallback omits authentication");Files.writeString(directory.resolve("audio.ogg"),"guest audio");return new AudioImporter.Result("id","Title",2);
        },failures);
        check(calls.get()==2&&result.title().equals("Title"),"Exactly one guest retry can recover format failure");
        check(Files.readString(folder.resolve("audio.ogg")).equals("guest audio"),"Fallback returns converted audio at normal transaction path");
        check(failures.size()==1&&failures.getFirst().signals().contains("JS_CHALLENGE_FAILED"),"Warning signals survive format failure classification");
        check(!LibraryStore.JSON.toJson(failures).contains("SYNTHETIC PRIVATE MARKER"),"Diagnostic report never includes raw subprocess secrets");
        check(Files.readString(cookie).equals("SYNTHETIC PRIVATE MARKER"),"Retry leaves cookie file untouched");
        calls.set(0);failures.clear();
        check(fails(()->AudioImporter.formatFallback(Files.createTempDirectory(work,"guest-no-retry-"),null,s->{},(directory,authentication)->{calls.incrementAndGet();throw AudioImporter.failure("Requested format is not available",false,"YouTube metadata",1);},failures))&&calls.get()==1,"Unauthenticated failures never loop");
        calls.set(0);failures.clear();
        check(fails(()->AudioImporter.formatFallback(Files.createTempDirectory(work,"restricted-no-retry-"),cookie,s->{},(directory,authentication)->{calls.incrementAndGet();throw AudioImporter.failure("Private video",true,"YouTube metadata",1);},failures))&&calls.get()==1,"Restricted videos do not trigger guest fallback");
        calls.set(0);failures.clear();
        check(fails(()->AudioImporter.formatFallback(Files.createTempDirectory(work,"failed-guest-"),cookie,s->{},(directory,authentication)->{calls.incrementAndGet();throw AudioImporter.failure("Requested format is not available",authentication!=null,"YouTube metadata",1);},failures))&&calls.get()==2&&failures.size()==2,"Both failures recorded with no third attempt");
        var command=AudioImporter.metadataCommand(List.of("yt-dlp"),"N688rGwaF2s");check(command.contains("--format")&&command.get(command.indexOf("--format")+1).equals(AudioImporter.AUDIO_FORMAT),"Metadata selection explicitly requests audio");
    }
    static Path convertTone()throws Exception {
        Path folder=Files.createTempDirectory(work,"audio-");Path source=folder.resolve("tone.wav");int rate=22050,samples=rate*2;
        ByteBuffer data=ByteBuffer.allocate(44+samples*2).order(ByteOrder.LITTLE_ENDIAN);
        data.put("RIFF".getBytes()).putInt(36+samples*2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(samples*2);
        for(int i=0;i<samples;i++)data.putShort((short)(Math.sin(i*2*Math.PI*440/rate)*500));Files.write(source,data.array());
        var tools=new NativeTools.Tools("not-used",ffmpeg,ffprobe,"not-used");
        var converted=AudioImporter.convert(source,"Generated test tone",folder,tools,10,10_000_000,1_000_000,30,s->{});
        check(converted.seconds()>1.9&&converted.seconds()<2.1,"Real ffprobe measures audio duration");
        byte[] bytes=Files.readAllBytes(folder.resolve("audio.ogg"));check(new String(bytes,0,4).equals("OggS"),"Real FFmpeg produces Ogg audio");
        check(fails(()->AudioImporter.convert(source,"Too long",folder,tools,1,10_000_000,1_000_000,30,s->{})),"Over-duration source rejected before conversion");
        return folder.resolve("audio.ogg");
    }
    static void benchInputTests() {
        BenchInput<String> held=new BenchInput<>();List<String> returned=new ArrayList<>();
        check(held.replace("empty disc")==null&&held.peek().equals("empty disc"),"Selecting a disc transfers one input into bench custody");
        BenchInput<String> nextTab=held;check(nextTab.peek().equals("empty disc"),"Switching tabs retains the same owned input");
        nextTab.replace("burned disc");check(held.peek().equals("burned disc"),"Burn/unburn updates the held input");
        String swapped=held.replace("another disc");returned.add(swapped);check(returned.equals(List.of("burned disc"))&&held.peek().equals("another disc"),"Swapping returns the previous disc exactly once");
        returned.add(held.close());check(returned.equals(List.of("burned disc","another disc"))&&held.peek()==null,"Closing releases current input");
        check(held.close()==null,"A following disconnect/disable close cannot duplicate the disc");
        check(fails(()->held.replace("forged after close")),"Closed session cannot accept or recreate input");
        BenchInput<String> remove=new BenchInput<>();remove.replace("disc");check(remove.take().equals("disc")&&remove.close()==null,"Removing input manually leaves nothing to return on close");
    }
    static void jukeboxGuardTests() {
        JukeboxUseGuard<String> guard=new JukeboxUseGuard<>();guard.inserted("owner:box",1000);
        check(!guard.canEject("owner:box",1001),"Immediate follow-up use cannot eject a newly inserted disc");
        check(!guard.canEject("owner:box",1500),"Continuous use extends the post-insert protection");
        check(guard.canEject("another-owner:box",1500),"Other players are not locked out of the jukebox");
        check(guard.canEject("owner:another-box",1500),"Other jukeboxes are unaffected");
        check(guard.canEject("owner:box",2100),"A separate later click can eject normally");
        guard.inserted("old",100);guard.prune(1000);check(guard.canEject("old",1000),"Expired insertion guards are removed");
    }
    static void packTests(Path audio)throws Exception {
        Path folder=Files.createTempDirectory(work,"packs-");WorkshopConfig config=config(0,2,86400);UUID owner=UUID.randomUUID();String id=id(),next=id();long now=System.currentTimeMillis();
        Path empty=PackFiles.build(folder.resolve("empty.zip"),"empty",Map.of(),s->audio,config);
        Path recorded=PackFiles.build(folder.resolve("recorded.zip"),"recorded",Map.of(id,song(id,owner,0,now)),s->audio,config);
        var base=PackFiles.inspect(empty,null);var content=PackFiles.inspect(recorded,null);
        check(content.songs().equals(Set.of(id))&&content.channels()==32,"Pack manifest includes immutable identities and channels");
        check(base.otherFingerprint().equals(content.otherFingerprint()),"Music-only update preserves unrelated-asset fingerprint");
        check(!base.hash().equals(content.hash()),"Pack content changes its hash");
        try(ZipFile zip=new ZipFile(recorded.toFile())) {
            check(zip.getEntry("assets/discworkshop/items/empty_disc.json")!=null,"Static models bundled with music");
            check(zip.getEntry("assets/minecraft/items/music_disc_13.json")==null,"No vanilla item-definition override");
            var sounds=com.google.gson.JsonParser.parseString(new String(zip.getInputStream(zip.getEntry("assets/discworkshop/sounds.json")).readAllBytes())).getAsJsonObject();
            check(sounds.size()==32&&sounds.has(PackFiles.soundEvent(id,31)),"Independent jukebox sound aliases");
            check(sounds.getAsJsonObject(PackFiles.soundEvent(id,0)).getAsJsonArray("sounds").get(0).getAsJsonObject().get("stream").getAsBoolean(),"Music streams instead of loading whole files into memory");
        }
        check(fails(()->PackFiles.inspect(recorded,"0".repeat(40))),"Wrong expected hash rejected");
        Path replacement=PackFiles.build(folder.resolve("replacement.zip"),"edited",Map.of(next,song(next,owner,0,now)),s->audio,config);
        var edit=PackFiles.inspect(replacement,null);check(!edit.songs().contains(id)&&edit.songs().contains(next),"Next pack omits replaced/deleted song");
        PackFiles.refreshAssets(recorded);var refreshed=PackFiles.inspect(recorded,null);
        check(refreshed.songs().equals(content.songs())&&refreshed.token().equals(content.token()),"Asset refresh preserves previously published song membership and token");
        String refreshedHash=refreshed.hash();PackFiles.refreshAssets(recorded);check(PackFiles.digest(recorded,"SHA-1").equals(refreshedHash),"Repeated startup does not rewrite unchanged visual assets");
        YamlConfiguration tiny=new YamlConfiguration();tiny.set("resource-pack.max-merged-bytes",100);tiny.set("resource-pack.reserved-other-bytes",0);
        check(fails(()->PackFiles.checkBudget(recorded,null,new WorkshopConfig(tiny))),"Candidate exceeding global pack budget rejected");
        YamlConfiguration large=new YamlConfiguration();large.set("resource-pack.max-merged-bytes",Files.size(recorded)+10);large.set("resource-pack.reserved-other-bytes",0);
        PackFiles.checkBudget(recorded,null,new WorkshopConfig(large));check(true,"Pack within budget accepted");
        check(fails(()->PackFiles.checkBudget(recorded,new PackFiles.Snapshot("x","x",Set.of(),"x",100,32),new WorkshopConfig(large))),"Other plugins count toward combined budget");
    }
    static void recoveryTests()throws Exception {
        Path folder=Files.createTempDirectory(work,"recovery-"),audio=folder.resolve("audio"),export=folder.resolve("export/DiscWorkshop.zip");Files.createDirectories(audio);Files.createDirectories(export.getParent());LibraryStore store=new LibraryStore(folder,config(0,2,86400));
        String orphan=id();Files.writeString(export,"candidate");Files.writeString(export.resolveSibling("rollback.zip"),"previous");Files.writeString(audio.resolve(orphan+".ogg"),"uncommitted");
        Files.writeString(folder.resolve("pending-import.json"),LibraryStore.JSON.toJson(new WorkshopLibrary.Journal(orphan,true)));
        WorkshopLibrary.recover(folder,audio,export,store);check(Files.readString(export).equals("previous"),"Interrupted publication restores old export");
        check(!Files.exists(audio.resolve(orphan+".ogg"))&&!Files.exists(folder.resolve("pending-import.json")),"Uncommitted audio and journal cleaned");
        UUID owner=UUID.randomUUID();String committed=id();store.commit(owner,"A",0,"",song(committed,owner,0,System.currentTimeMillis()),System.currentTimeMillis());
        Files.writeString(export,"committed candidate");Files.writeString(export.resolveSibling("rollback.zip"),"old export");Files.writeString(audio.resolve(committed+".ogg"),"committed audio");
        Files.writeString(folder.resolve("pending-import.json"),LibraryStore.JSON.toJson(new WorkshopLibrary.Journal(committed,true)));
        WorkshopLibrary.recover(folder,audio,export,store);check(Files.readString(export).equals("committed candidate")&&Files.exists(audio.resolve(committed+".ogg")),"Committed transaction survives cleanup interruption");
        Files.writeString(folder.resolve("pending-import.json"),LibraryStore.JSON.toJson(new WorkshopLibrary.Journal(id(),true)));
        check(fails(()->WorkshopLibrary.recover(folder,audio,export,store)),"Missing rollback stops unsafe recovery");
    }
    static final class Gateway implements PackGateway {
        final Map<String,PackFiles.Snapshot> snapshots=new HashMap<>();final Map<UUID,EmbeddedChannel> channels=new HashMap<>();
        String latest;boolean ready=true;boolean cache=true;
        @Override public boolean ready(){return ready;}
        @Override public void send(Player p){channels.get(p.getUniqueId()).writeOutbound(packet(RspmBridge.PACK_ID,latest));}
        @Override public PackFiles.Snapshot cached(String hash){return cache?snapshots.get(hash):null;}
        @Override public PackFiles.Snapshot snapshot(String hash){return snapshots.get(hash==null?latest:hash);}
    }
    static Player player(UUID id){return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class<?>[]{Player.class},(p,m,a)->switch(m.getName()){case "getUniqueId"->id;case "getName"->"OfflineTest";case "toString"->"OfflineTest["+id+"]";case "hashCode"->id.hashCode();case "equals"->p==a[0];default->throw new UnsupportedOperationException(m.getName());});}
    static ClientboundResourcePackPushPacket packet(UUID pack,String hash){return new ClientboundResourcePackPushPacket(pack,"https://example.invalid/pack.zip",hash,false,Optional.empty());}
    static void ack(DeliveryGate gate,Player player,PlayerResourcePackStatusEvent.Status status){gate.status(new PlayerResourcePackStatusEvent(player,RspmBridge.PACK_ID,status));}
    static void pump(EmbeddedChannel c)throws Exception{for(int i=0;i<30;i++){c.runPendingTasks();Thread.sleep(5);}}
    static void networkTests()throws Exception {
        Gateway gateway=new Gateway();UUID id=UUID.randomUUID();Player player=player(id);Set<UUID> automatic=new HashSet<>();AtomicInteger notices=new AtomicInteger();
        String first="1".repeat(40),second="2".repeat(40),third="3".repeat(40),fourth="4".repeat(40);String a=id(),b=id(),c=id();
        gateway.snapshots.put(first,new PackFiles.Snapshot(first,"one",Set.of(a),"same-other-assets",0,32));
        gateway.snapshots.put(second,new PackFiles.Snapshot(second,"two",Set.of(a,b),"same-other-assets",0,32));
        gateway.snapshots.put(third,new PackFiles.Snapshot(third,"three",Set.of(a,b,c),"changed-other-assets",0,32));
        gateway.snapshots.put(fourth,new PackFiles.Snapshot(fourth,"four",Set.of(b,c),"changed-other-assets",0,32));
        try(DeliveryGate gate=new DeliveryGate(gateway,automatic::contains,5000,10000,(p,s)->notices.incrementAndGet())){
            EmbeddedChannel channel=new EmbeddedChannel(gate.handler(id));
            gateway.channels.put(id,channel);gateway.latest=first;channel.writeOutbound(packet(RspmBridge.PACK_ID,first));
            check(channel.readOutbound() instanceof ClientboundResourcePackPushPacket,"Initial pack allowed despite opt-out");check(!gate.has(id,a),"Send alone does not grant song readiness");
            ack(gate,player,PlayerResourcePackStatusEvent.Status.ACCEPTED);check(!gate.has(id,a),"ACCEPTED alone does not grant readiness");
            ack(gate,player,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);check(gate.has(id,a),"Loaded status records exact snapshot");
            channel.writeOutbound(packet(RspmBridge.PACK_ID,second));check(channel.readOutbound()==null&&!gate.has(id,b),"Opt-out suppresses music-only update");
            gateway.latest=second;gate.manual(player);check(channel.readOutbound() instanceof ClientboundResourcePackPushPacket,"Manual update bypasses opt-out");
            ack(gate,player,PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD);check(gate.has(id,a)&&!gate.has(id,b),"Failed download does not falsely grant new songs");
            gate.manual(player);check(channel.readOutbound()!=null,"Manual retry allowed");ack(gate,player,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);check(gate.has(id,b),"Successful manual update grants new song");
            channel.writeOutbound(packet(RspmBridge.PACK_ID,third));check(channel.readOutbound()!=null,"Unrelated plugin asset update bypasses music opt-out");ack(gate,player,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);
            channel.writeOutbound(packet(RspmBridge.PACK_ID,third));check(channel.readOutbound()==null,"Duplicate already-loaded pack suppressed");
            channel.writeOutbound(packet(UUID.randomUUID(),first));check(channel.readOutbound()!=null,"Other pack UUID never filtered");
            channel.writeOutbound("ordinary packet");check(channel.readOutbound().equals("ordinary packet"),"Other packet types pass unchanged");
            automatic.add(id);channel.writeOutbound(packet(RspmBridge.PACK_ID,second));check(channel.readOutbound()!=null,"Subscribed player receives update");
            channel.writeOutbound(packet(RspmBridge.PACK_ID,fourth));check(channel.readOutbound()==null,"Overlapping request queued instead of sent");
            ack(gate,player,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);channel.runPendingTasks();check(channel.readOutbound()!=null,"Queued request sent after previous terminal status");
            check(gate.has(id,a),"First acknowledgement did not acknowledge queued pack");ack(gate,player,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);check(!gate.has(id,a)&&gate.has(id,c),"Second acknowledgement maps to queued snapshot");
            gateway.cache=false;channel.writeOutbound(packet(RspmBridge.PACK_ID,first));pump(channel);check(channel.readOutbound()!=null,"Uncached pack metadata resolved off network thread");ack(gate,player,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);check(gate.has(id,a),"Uncached metadata also grants accurate readiness");
            gate.forget(id);check(!gate.has(id,a),"Disconnect clears loaded state");channel.finishAndReleaseAll();
        }
    }
    public static void main(String[] args)throws Exception {
        work=Path.of(args[0]);Files.createDirectories(work);ffmpeg=args[1];ffprobe=args[2];
        group("persistent slots, ownership, quota, cooldown, notifications",OfflineChecks::storeTests);
        group("atomic disk failure preserves current song",OfflineChecks::failureTests);
        group("persisted inactivity and offline expiration",OfflineChecks::expirationTests);
        group("URL validation and public-address restriction",OfflineChecks::sourceTests);
        group("audio metadata selection, bounded guest fallback, private diagnostics",OfflineChecks::youtubeRetryTests);
        group("bench custody across tabs, swaps, removal and repeated close",OfflineChecks::benchInputTests);
        group("jukebox follow-up packet and held-use protection",OfflineChecks::jukeboxGuardTests);
        group("bench placement faces its placer in all cardinal directions",()->{
            check(BenchVisuals.facingYaw(0)==180,"South placement faces north");
            check(BenchVisuals.facingYaw(90)==270,"West placement faces east");
            check(BenchVisuals.facingYaw(180)==0,"North placement faces south");
            check(BenchVisuals.facingYaw(-90)==90,"East placement faces west");
            check(BenchVisuals.facingYaw(360)==180&&BenchVisuals.facingYaw(-450)==90,"Wrapped yaw preserves direction");
        });
        final Path[] audio={null};group("real FFmpeg/ffprobe conversion",()->audio[0]=convertTone());
        group("resource assets, music manifest, sound channels, merged budget",()->packTests(audio[0]));
        group("interrupted and committed transaction recovery",OfflineChecks::recoveryTests);
        group("real Paper packet records through in-memory Netty adapter",OfflineChecks::networkTests);
        Map<String,Object> report=new LinkedHashMap<>();report.put("assertions",assertions);report.put("results",results);report.put("livePaperServer","BLOCKED: sandbox denies loopback sockets");report.put("officialResourcePackManager","Run tools/verify-official-rspm.mjs; see official-rspm-results.json for separate official-binary checks");
        Path reportPath=work.getParent().getParent().resolve("validation/offline-results.json");Files.createDirectories(reportPath.getParent());Files.writeString(reportPath,LibraryStore.JSON.toJson(report));
        System.out.println("ALL "+assertions+" OFFLINE CHECKS PASSED");
    }
}
