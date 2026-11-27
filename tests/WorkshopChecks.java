package com.urlcustomdiscs.workshop;

import com.mojang.authlib.GameProfile;
import io.netty.channel.*;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.*;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.craftbukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

/** In-server behavioral checks; included only in an isolated test copy of the plugin. */
public final class WorkshopChecks {
    final DiscWorkshop plugin=(DiscWorkshop)Bukkit.getPluginManager().getPlugin("URLCustomDiscs");
    final Map<UUID,EmbeddedChannel> channels=new HashMap<>();
    final Map<UUID,List<ClientboundResourcePackPushPacket>> sent=new HashMap<>();
    Player a,b;Location bench;
    CompletableFuture<LibraryStore.Song> future;
    String first,replacement,deletedHash;
    final Path root=plugin.getDataFolder().toPath();
    final UUID ownerA=UUID.nameUUIDFromBytes("WorkshopA".getBytes()),ownerB=UUID.nameUUIDFromBytes("WorkshopB".getBytes());
    public void pump(){for(var e:channels.entrySet()){EmbeddedChannel c=e.getValue();c.runPendingTasks();Object packet;while((packet=c.readOutbound())!=null)if(packet instanceof ClientboundResourcePackPushPacket pack)sent.computeIfAbsent(e.getKey(),id->new ArrayList<>()).add(pack);}}
    void check(boolean value,String description){if(!value)throw new AssertionError(description);}
    Player player(String name){
        var server=((CraftServer)Bukkit.getServer()).getServer();var world=((CraftWorld)Bukkit.getWorlds().getFirst()).getHandle();
        var profile=new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()),name);
        var handle=new ServerPlayer(server,world,profile,ClientInformation.createDefault()){@Override public boolean isImmobile(){return false;}};
        EmbeddedChannel channel=new EmbeddedChannel();channel.pipeline().addLast("packet_handler",new ChannelInboundHandlerAdapter());
        Connection connection=new Connection(PacketFlow.SERVERBOUND);connection.channel=channel;
        handle.connection=new ServerGamePacketListenerImpl(server,connection,handle,CommonListenerCookie.createInitial(profile,false)){
            @Override public void send(Packet<?> packet){channel.writeOutbound(packet);}
            @Override public void send(Packet<?> packet,ChannelFutureListener listener){channel.writeOutbound(packet);}
        };
        handle.snapTo(.5,80,.5,0,0);handle.setNoGravity(true);
        server.getPlayerList().getPlayers().add(handle);server.getPlayerList().getPlayersByUUID().put(handle.getUUID(),handle);world.addNewPlayer(handle);
        Player player=handle.getBukkitEntity();player.setOp(true);channels.put(player.getUniqueId(),channel);
        try{plugin.delivery.attach(player);}catch(Exception e){throw new IllegalStateException(e);}return player;
    }
    void ack(Player p){plugin.status(new PlayerResourcePackStatusEvent(p,RspmBridge.PACK_ID,PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));}
    int sends(Player p){pump();return sent.getOrDefault(p.getUniqueId(),List.of()).size();}
    void click(Player p,int cell){plugin.menus.activate(p,(WorkshopMenu.View)p.getOpenInventory().getTopInventory().getHolder(),cell,ClickType.LEFT,-1,false);}
    Block box(int x){Block block=a.getWorld().getBlockAt(x,80,0);block.setType(Material.JUKEBOX);return block;}
    void interact(Player p,Block block){plugin.interact(new PlayerInteractEvent(p,Action.RIGHT_CLICK_BLOCK,p.getInventory().getItemInMainHand(),block,BlockFace.UP,EquipmentSlot.HAND));}
    void importTone(int slot,String title){
        String expected=plugin.store.slot(ownerA,slot);String id=UUID.randomUUID().toString();future=new CompletableFuture<>();plugin.library.busy.add(ownerA);
        plugin.library.worker.execute(()->{Path work=null;try{
            work=Files.createTempDirectory(root,"test-tone-");Path wav=work.resolve("source.wav");int rate=22050,samples=rate*120;
            ByteBuffer data=ByteBuffer.allocate(44+samples*2).order(ByteOrder.LITTLE_ENDIAN);
            data.put("RIFF".getBytes()).putInt(36+samples*2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(samples*2);
            for(int i=0;i<samples;i++)data.putShort((short)(Math.sin(i*2*Math.PI*440/rate)*500));Files.write(wav,data.array());
            var tools=plugin.library.tools.ensure(s->{});var result=AudioImporter.convert(wav,title,work,tools,plugin.settings.maxSeconds,plugin.settings.maxSource,plugin.settings.maxSong,60,s->{});
            future.complete(plugin.library.publish(ownerA,"WorkshopA",slot,expected,id,"fixture:generated-tone",title,result.seconds(),work.resolve("audio.ogg"),s->{}));
        }catch(Throwable e){future.completeExceptionally(e);}finally{plugin.library.busy.remove(ownerA);}});
    }
    void ensureFuture()throws Exception{check(future!=null&&future.isDone(),"Tone import did not finish");future.get();}
    public void check(String name)throws Exception {
        switch(name){
            case "setup" -> {
                check(plugin.isEnabled(),"Workshop enabled");check(plugin.bridge.ready(),"Fixture pack published");
                a=player("WorkshopA");b=player("WorkshopB");a.getWorld().setChunkForceLoaded(0,0,true);bench=box(1).getLocation();
                Jukebox burner=(Jukebox)bench.getBlock().getState();burner.getPersistentDataContainer().set(plugin.items.kind,PersistentDataType.STRING,"burner");burner.update();
                check(plugin.burner(bench.getBlock()),"Placed marker identifies burner");check(plugin.settings.slots==2,"Two default slots");
                check(plugin.items.kind(plugin.items.blank()).equals("disc"),"Blank item marker");check(plugin.items.burner(plugin.items.burner()),"Burner item marker");
                plugin.store.toggle(ownerB,b.getName());check(!plugin.store.autoUpdate(ownerB),"B opted out persistently");
                plugin.delivery.manual(a);plugin.delivery.manual(b);
            }
            case "initial_ack" -> {
                check(sends(a)==1&&sends(b)==1,"Initial packs delivered to both players: "+sends(a)+"/"+sends(b));ack(a);ack(b);
            }
            case "recipe" -> {
                check(Bukkit.getRecipe(NamespacedKey.fromString("discworkshop:empty_disc"))!=null,"Datapack empty-disc recipe loaded");
                check(Bukkit.getRecipe(NamespacedKey.fromString("discworkshop:disc_burner"))!=null,"Datapack burner recipe loaded");
                a.openWorkbench(a.getLocation(),true);ItemStack[] matrix=new ItemStack[9];
                for(int i=0;i<9;i++)matrix[i]=new ItemStack(i<3?Material.RESIN_CLUMP:i==4?Material.GOLD_INGOT:i<6?Material.GOLD_NUGGET:Material.GLASS);
                ((CraftingInventory)a.getOpenInventory().getTopInventory()).setMatrix(matrix);
                check(plugin.items.disc(((CraftingInventory)a.getOpenInventory().getTopInventory()).getResult()),"Actual crafting grid produces blank disc");a.closeInventory();
                a.openWorkbench(a.getLocation(),true);matrix=new ItemStack[9];for(int i:new int[]{1,3,5,7})matrix[i]=new ItemStack(Material.ECHO_SHARD);matrix[4]=new ItemStack(Material.JUKEBOX);
                ((CraftingInventory)a.getOpenInventory().getTopInventory()).setMatrix(matrix);
                check(plugin.items.burner(((CraftingInventory)a.getOpenInventory().getTopInventory()).getResult()),"Actual crafting grid produces burner");a.closeInventory();
            }
            case "store" -> storeChecks();
            case "urls" -> {
                for(String url:List.of("https://youtu.be/jNQXAC9IVRw","https://music.youtube.com/watch?v=jNQXAC9IVRw","https://youtube.com/shorts/jNQXAC9IVRw"))check(AudioSource.parse(url).youtube().equals("jNQXAC9IVRw"),"Parse YouTube link");
                check(AudioSource.parse("https://example.com/song.mp3?download=1").youtube()==null,"Direct audio accepted");
                for(String url:List.of("file:///etc/passwd","C:/song.mp3","https://user:password@example.com/song.mp3","https://example.com:123/song.mp3","https://youtube.com/playlist?list=123","https://youtu.be/invalid")){
                    boolean rejected=false;try{AudioSource.parse(url);}catch(IllegalArgumentException e){rejected=true;}check(rejected,"Unsafe/invalid URL rejected");
                }
                for(String host:List.of("http://127.0.0.1/a","http://[::1]/a","http://169.254.169.254/a","http://10.0.0.1/a","http://100.64.0.1/a")){
                    boolean rejected=false;try{AudioSource.publicHost(java.net.URI.create(host));}catch(IOException e){rejected=true;}check(rejected,"Private address rejected");
                }
            }
            case "create" -> importTone(0,"First tone");
            case "created" -> {
                ensureFuture();first=future.get().id();check(plugin.store.song(first)!=null,"Song committed");
                check(sends(a)==2,"Auto-on A received new pack: "+sends(a));check(sends(b)==1,"Auto-off B did not receive music update: "+sends(b));
                check(!plugin.delivery.has(ownerA,first),"Sending does not grant readiness");ack(a);check(plugin.delivery.has(ownerA,first),"Success acknowledges exact song membership");check(!plugin.delivery.has(ownerB,first),"B retains old pack membership");
                var snapshot=plugin.bridge.snapshot(null);check(snapshot.songs().contains(first),"Merged output contains song");
                check(Files.readString(root.resolve("library.json")).contains(first),"Song persisted on disk");
            }
            case "burn" -> {
                a.getInventory().setItem(0,plugin.items.blank());a.getInventory().setHeldItemSlot(0);plugin.menus.open(a,bench);click(a,10);
                check(((WorkshopMenu.View)a.getOpenInventory().getTopInventory().getHolder()).tab==WorkshopMenu.Tab.CONFIRM,"Burn requires confirmation");click(a,20);
                check(a.getInventory().getItem(0)==null||a.getInventory().getItem(0).getType().isAir(),"Bench takes the input out of player inventory");
                check(first.equals(plugin.items.song(a.getOpenInventory().getTopInventory().getItem(49))),"Burned disc stays in the bench slot");
                check(plugin.store.songs().size()==1&&sends(b)==1,"Burn does not add a song or reload packs");a.closeInventory();
                check(first.equals(plugin.items.song(a.getInventory().getItem(0))),"Closing returns burned input to inventory");
                b.getInventory().setItem(0,plugin.items.recorded(first));
            }
            case "unburn" -> {
                plugin.menus.open(a,bench);click(a,2);click(a,22);click(a,20);
                check(plugin.items.song(a.getOpenInventory().getTopInventory().getItem(49))==null,"Unburn empties held disc in bench");check(first.equals(plugin.items.song(b.getInventory().getItem(0))),"Other copy remains recorded");
                check(plugin.store.song(first)!=null,"Unburn does not delete song");a.closeInventory();a.getInventory().setItem(0,plugin.items.recorded(first));
            }
            case "play" -> {
                interact(a,box(3));check(plugin.playback.playing.size()==1,"Jukebox starts custom playback");
                check(a.getInventory().getItemInMainHand().getType().isAir(),"Insertion consumes survival disc");
                check(plugin.store.account(ownerB,b.getName()).notified().contains(first),"Missing song gives persisted private notification");
                check(!plugin.store.notifyMissing(ownerB,b.getName(),first),"Repeated missing-song notification suppressed");
                check(plugin.store.song(first).lastPlayed()>0,"Actual listener resets expiration");
            }
            case "edit" -> importTone(0,"Replacement tone");
            case "edited" -> {
                ensureFuture();replacement=future.get().id();check(!replacement.equals(first),"Replacement gets immutable identity");check(plugin.store.song(first)==null,"Previous identity invalidated");
                plugin.playback.invalidate();check(plugin.playback.playing.isEmpty(),"Editing stops previous playback");
                check(plugin.items.song(b.getInventory().getItem(0))==null,"Other player's old copy becomes empty");
                check(plugin.items.song(((Jukebox)a.getWorld().getBlockAt(3,80,0).getState()).getRecord())==null,"Inserted old disc becomes empty");
                check(!Files.exists(plugin.library.audio.resolve(first+".ogg")),"Previous source audio deleted");
                check(sends(a)==3&&sends(b)==1,"Only subscribed player refreshed on edit");ack(a);
            }
            case "manual" -> plugin.delivery.manual(b);
            case "manual_ack" -> {check(sends(b)==2,"Opted-out player can request an update");ack(b);check(plugin.delivery.has(ownerB,replacement),"Manual update grants song after successful load");}
            case "create_second" -> importTone(1,"Second slot tone");
            case "second_created" -> {ensureFuture();check(plugin.store.songs().size()==2,"Second song slot works");ack(a);}
            case "delete" -> {
                String id=plugin.store.slot(ownerA,1);deletedHash=PackFiles.digest(plugin.library.export,"SHA-1");int beforeA=sends(a),beforeB=sends(b);
                ItemStack stale=plugin.items.recorded(id);plugin.library.delete(ownerA,id,false);
                check(plugin.store.song(id)==null&&plugin.store.slot(ownerA,1).isEmpty(),"Deleting frees owned slot");
                check(PackFiles.digest(plugin.library.export,"SHA-1").equals(deletedHash),"Deletion leaves watched export untouched");
                check(plugin.items.normalize(stale)&&plugin.items.song(stale)==null,"Stale copies sanitize when handled");check(sends(a)==beforeA&&sends(b)==beforeB,"Deleting triggers no player send");
                Files.writeString(root.resolve("expected-replacement.txt"),replacement);Files.writeString(root.resolve("deleted-source-id.txt"),id);
            }
            case "expire" -> {
                String id=UUID.randomUUID().toString();long old=System.currentTimeMillis()-90_000_000;
                var song=new LibraryStore.Song(id,"Unused tone",60,ownerB.toString(),0,"fixture:tone",old,0);
                Files.copy(plugin.library.audio.resolve(replacement+".ogg"),plugin.library.audio.resolve(id+".ogg"));
                plugin.store.commit(ownerB,b.getName(),0,"",song,old);String before=PackFiles.digest(plugin.library.export,"SHA-1");plugin.library.expire(System.currentTimeMillis());
                check(plugin.store.song(id)==null&&plugin.store.slot(ownerB,0).isEmpty(),"Unused song expires and frees slot");check(PackFiles.digest(plugin.library.export,"SHA-1").equals(before),"Expiry does not rewrite pack");check(!plugin.store.account(ownerB,b.getName()).notices().isEmpty(),"Expiry notifies owner");
            }
            case "other_pack" -> {Files.writeString(root.getParent().resolve("ResourcePackManager/other.txt"),"unrelated-plugin-v2");}
            case "other_ack" -> {check(sends(b)==3,"Other plugin update bypasses music-only opt-out: "+sends(b));ack(a);ack(b);}
            case "recovery_prepare" -> {
                String id=UUID.randomUUID().toString();Files.copy(plugin.library.export,root.resolve("export/rollback.zip"),StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(root.resolve("expected-export-hash.txt"),PackFiles.digest(plugin.library.export,"SHA-1"));Files.writeString(root.resolve("orphan-id.txt"),id);
                Files.write(plugin.library.audio.resolve(id+".ogg"),new byte[]{1,2,3});
                LibraryStore.atomic(root.resolve("pending-import.json"),LibraryStore.JSON.toJson(new WorkshopLibrary.Journal(id,true)).getBytes());
                Files.writeString(plugin.library.export,"interrupted candidate");
            }
            case "restart" -> {
                String id=Files.readString(root.resolve("expected-replacement.txt"));check(plugin.store.song(id)!=null,"Song survives restart");
                check(!plugin.store.autoUpdate(ownerB),"Player preference survives restart");check(plugin.store.slot(ownerA,1).isEmpty(),"Deleted slot stays empty");
                check(!Files.exists(root.resolve("pending-import.json")),"Recovery journal reconciled");check(!Files.exists(plugin.library.audio.resolve(Files.readString(root.resolve("orphan-id.txt"))+".ogg")),"Uncommitted audio removed on recovery");
                check(PackFiles.digest(plugin.library.export,"SHA-1").equals(Files.readString(root.resolve("expected-export-hash.txt"))),"Previous export restored on restart");
            }
            default -> throw new IllegalArgumentException(name);
        }
    }
    void storeChecks()throws Exception {
        var config=new org.bukkit.configuration.file.YamlConfiguration();config.set("library.slots-per-player",2);config.set("library.edit-cooldown-seconds",600);
        Path path=Files.createTempDirectory(root,"test-store-");WorkshopConfig settings=new WorkshopConfig(config);LibraryStore store=new LibraryStore(path,settings);long now=System.currentTimeMillis();
        String id=UUID.randomUUID().toString();var song=new LibraryStore.Song(id,"Test",60,ownerA.toString(),0,"fixture:test",now,0);store.commit(ownerA,"A",0,"",song,now);
        boolean rejected=false;try{store.checkImport(ownerA,1,now+1000);}catch(IOException e){rejected=true;}check(rejected,"Per-player cooldown enforced");
        rejected=false;try{store.delete(ownerB,id,null);}catch(IOException e){rejected=true;}check(rejected&&store.song(id)!=null,"Other player cannot delete song");
        rejected=false;try{store.checkImport(ownerA,2,now+700000);}catch(IOException e){rejected=true;}check(rejected,"Quota checked");
        store.toggle(ownerA,"A");LibraryStore reloaded=new LibraryStore(path,settings);check(!reloaded.autoUpdate(ownerA)&&reloaded.waitMillis(ownerA,now+1000)>0,"Cooldown and preference persist");
        String before=Files.readString(path.resolve("library.json"));Files.createDirectory(path.resolve("library.json-block"));
        rejected=false;try{reloaded.commit(ownerA,"A",0,"wrong",new LibraryStore.Song(UUID.randomUUID().toString(),"Changed",60,ownerA.toString(),0,"fixture:x",now,0),now+700000);}catch(IOException e){rejected=true;}
        check(rejected&&Files.readString(path.resolve("library.json")).equals(before),"Failed replacement preserves state");
    }
}
