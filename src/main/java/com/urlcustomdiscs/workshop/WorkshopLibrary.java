package com.urlcustomdiscs.workshop;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Serial audio/pack transactions, with a durable rollback journal for crashes and publication failures. */
final class WorkshopLibrary implements AutoCloseable {
    private final DiscWorkshop plugin;
    final Path root,audio,export;
    private final Path journal,rollback;
    final NativeTools tools;
    final YouTubeCookies cookies;
    final ThreadPoolExecutor worker;
    final Set<UUID> busy=ConcurrentHashMap.newKeySet();
    private final Map<UUID,Long> retryAfter=new ConcurrentHashMap<>();
    volatile String error;
    private volatile boolean closed;
    record Journal(String song,boolean previousExport) {}
    WorkshopLibrary(DiscWorkshop plugin) throws Exception {
        this.plugin=plugin;root=plugin.getDataFolder().toPath().toAbsolutePath();audio=root.resolve("audio");
        export=root.resolve("export/DiscWorkshop.zip");journal=root.resolve("pending-import.json");rollback=root.resolve("export/rollback.zip");
        Files.createDirectories(audio);Files.createDirectories(export.getParent());
        tools=new NativeTools(root,plugin.getConfig());cookies=new YouTubeCookies(root,plugin.getConfig().getString("youtube.cookies-file","auto"));
        recover();
        for(var song:plugin.store.songs().values())if(!Files.isRegularFile(audio.resolve(song.id()+".ogg")))throw new IOException("Missing stored audio for "+song.title()+". Restore the plugin data folder backup.");
        if(!Files.isRegularFile(export)) {
            Path staged=root.resolve("export/initial.zip");
            PackFiles.build(staged,UUID.randomUUID().toString(),plugin.store.songs(),id->audio.resolve(id+".ogg"),plugin.settings);
            LibraryStore.move(staged,export);
        }
        PackFiles.refreshAssets(export);
        worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(plugin.settings.queueSize),
            r->{Thread t=new Thread(r,"DiscWorkshop-import");t.setDaemon(true);return t;});
        // Tombstoned audio and abandoned private work folders never become new library entries.
        pruneAudio();
    }
    private void recover() throws IOException {
        boolean pending=Files.isRegularFile(journal);
        recover(root,audio,export,plugin.store);
        if(pending)plugin.getLogger().info("Recovered an interrupted song transaction.");
    }
    static void recover(Path root,Path audio,Path export,LibraryStore store) throws IOException {
        Path journal=root.resolve("pending-import.json"),rollback=root.resolve("export/rollback.zip");
        if(!Files.isRegularFile(journal))return;
        Journal pending;
        try {pending=LibraryStore.JSON.fromJson(Files.readString(journal),Journal.class);UUID.fromString(pending.song());}
        catch(Exception e){throw new IOException("Invalid import recovery journal; restore a backup.",e);}
        if(store.song(pending.song())==null) {
            if(pending.previousExport()) {
                if(!Files.isRegularFile(rollback))throw new IOException("Import recovery needs export/rollback.zip; restore a backup.");
                LibraryStore.move(rollback,export);
            } else Files.deleteIfExists(export);
            Files.deleteIfExists(audio.resolve(pending.song()+".ogg"));
        }
        Files.deleteIfExists(journal);Files.deleteIfExists(rollback);
    }
    CompletableFuture<LibraryStore.Song> request(UUID owner,String name,int slot,AudioSource.Source source,Consumer<String> progress) {
        CompletableFuture<LibraryStore.Song> future=new CompletableFuture<>();
        try {
            if(closed)throw new IOException("The workshop is shutting down.");
            if(plugin.delivery.error!=null)throw new IOException("Pack delivery needs administrator attention: "+plugin.delivery.error);
            plugin.store.checkImport(owner,slot,System.currentTimeMillis());
            if(retryAfter.getOrDefault(owner,0L)>System.currentTimeMillis())throw new IOException("Wait a few seconds before retrying.");
            if(!busy.add(owner))throw new IOException("You already have a song import running.");
            String expected=plugin.store.slot(owner,slot);
            try {
                worker.execute(()->{
                    try {future.complete(importSong(owner,name,slot,expected,source,progress));error=null;}
                    catch(Exception e){error=Objects.toString(e.getMessage(),"Import failed");plugin.getLogger().warning("Song import failed: "+error.replaceAll("[\\r\\n]+"," "));future.completeExceptionally(e);}
                    finally {busy.remove(owner);retryAfter.put(owner,System.currentTimeMillis()+plugin.settings.retryDelay);}
                });
            } catch(RejectedExecutionException full) {busy.remove(owner);throw new IOException("The server import queue is full. Try again shortly.");}
        } catch(Exception e){future.completeExceptionally(e);}
        return future;
    }
    private LibraryStore.Song importSong(UUID owner,String name,int slot,String expected,AudioSource.Source source,Consumer<String> progress) throws Exception {
        Path work=Files.createTempDirectory(root,"import-");String id=UUID.randomUUID().toString();
        try {
            if(plugin.debugImports)plugin.getLogger().info("Import debug: "+tools.summary()+"; source="+(source.youtube()!=null?"YouTube":"direct audio")+"; "+cookies.status());
            var installed=tools.ensure(progress);
            Consumer<String> messages=message->{progress.accept(message);if(plugin.debugImports)plugin.getLogger().info("Import debug: "+message);};
            AudioImporter.Result result=source.youtube()!=null
                ?AudioImporter.download(source.youtube(),work,installed,cookies.snapshot(work),plugin.settings.maxSeconds,plugin.settings.maxSource,plugin.settings.maxSong,plugin.settings.importTimeout,messages,
                    report->plugin.getLogger().warning("YouTube diagnostic: "+LibraryStore.JSON.toJson(report).replaceAll("[\\r\\n]+"," ")))
                :AudioImporter.direct(source.url(),work,installed,plugin.settings.maxSeconds,plugin.settings.maxSource,plugin.settings.maxSong,plugin.settings.importTimeout,messages);
            LibraryStore.Song song=publish(owner,name,slot,expected,id,source.url(),result.title(),result.seconds(),work.resolve("audio.ogg"),messages);
            if(plugin.debugImports)plugin.getLogger().info("Import debug: song publication succeeded.");return song;
        } finally {removeWork(work);}
    }
    LibraryStore.Song publish(UUID owner,String name,int slot,String expected,String id,String source,String title,double seconds,Path converted,Consumer<String> progress) throws Exception {
        // Never overwrite an unresolved recovery journal from an earlier failed job.
        if(Files.isRegularFile(journal))recover();
        plugin.store.checkImport(owner,slot,System.currentTimeMillis());
        if(!Double.isFinite(seconds)||seconds<=0||seconds>plugin.settings.maxSeconds||!Files.isRegularFile(converted)||Files.size(converted)>plugin.settings.maxSong)
            throw new IOException("Converted song exceeds the server limits.");
        long audioBytes=Files.size(converted);
        for(String existing:plugin.store.songs().keySet())if(!existing.equals(expected))audioBytes+=Files.size(audio.resolve(existing+".ogg"));
        if(audioBytes>plugin.settings.maxAudio)throw new IOException("The server's total music size limit is full.");
        long now=System.currentTimeMillis();title=title.replaceAll("[\\p{Cc}\\p{Cf}]","");if(title.isBlank())title="Custom song";if(title.length()>120)title=title.substring(0,120);
        LibraryStore.Song song=new LibraryStore.Song(id,title,seconds,owner.toString(),slot,source,now,0);
        Map<String,LibraryStore.Song> songs=new TreeMap<>(plugin.store.songs());songs.remove(expected);songs.put(id,song);
        String token=UUID.randomUUID().toString();Path candidate=Files.createTempFile(root,"candidate-",".zip");
        boolean journaled=false,committed=false;
        try {
            progress.accept("Building the updated music pack.");
            PackFiles.build(candidate,token,songs,key->key.equals(id)?converted:audio.resolve(key+".ogg"),plugin.settings);
            PackFiles.Snapshot current=plugin.bridge.snapshot(null);
            PackFiles.checkBudget(candidate,current,plugin.settings);
            boolean previous=Files.isRegularFile(export);if(previous)Files.copy(export,rollback,StandardCopyOption.REPLACE_EXISTING);
            LibraryStore.atomic(journal,LibraryStore.JSON.toJson(new Journal(id,previous)).getBytes(StandardCharsets.UTF_8));journaled=true;
            Files.copy(converted,audio.resolve(id+".ogg"),StandardCopyOption.REPLACE_EXISTING);
            LibraryStore.move(candidate,export);
            progress.accept("ResourcePackManager is merging and hosting the update.");
            PackFiles.Snapshot published=plugin.bridge.await(token,plugin.settings.publicationTimeout);
            if(Files.size(plugin.bridge.output())>plugin.settings.maxMerged)throw new IOException("The merged resource pack exceeds the hosting size limit.");
            if(!published.songs().contains(id))throw new IOException("The merged resource pack is missing the imported song.");
            LibraryStore.Song old=plugin.store.commit(owner,name,slot,expected,song,System.currentTimeMillis());committed=true;
            try {
                Files.deleteIfExists(journal);Files.deleteIfExists(rollback);
                if(old!=null)Files.deleteIfExists(audio.resolve(old.id()+".ogg"));
            } catch(IOException cleanup) {plugin.getLogger().warning("Song saved; obsolete import files will be cleaned on restart: "+cleanup.getMessage());}
            return song;
        } catch(Exception failure) {
            if(!committed&&journaled) {
                try {recover();}catch(IOException rollbackFailure){failure.addSuppressed(rollbackFailure);error="Import rollback failed; restart after restoring a backup.";}
            }
            throw failure;
        } finally {Files.deleteIfExists(candidate);}
    }
    void delete(UUID owner,String id,boolean expired) throws IOException {
        if(busy.contains(owner))throw new IOException("Wait for your import to finish before deleting a song.");
        LibraryStore.Song song=plugin.store.song(id);if(song==null)return;
        LibraryStore.Song removed=plugin.store.delete(owner,id,expired?"Expired unused song: "+song.title()+". Slot "+(song.slot()+1)+" is empty.":null);
        if(removed!=null) {
            try {worker.execute(()->{try{Files.deleteIfExists(audio.resolve(id+".ogg"));}catch(IOException e){error="Could not remove deleted source audio: "+id;}});}
            catch(RejectedExecutionException ignored){/* Source deletion retries on startup; logical invalidation already committed. */}
        }
    }
    void expire(long now) {
        if(plugin.settings.expiration==0)return;
        for(var song:plugin.store.expired(now)) {
            if(busy.contains(UUID.fromString(song.owner())))continue;
            try{delete(UUID.fromString(song.owner()),song.id(),true);}catch(IOException e){error=e.getMessage();}
        }
    }
    private void pruneAudio() throws IOException {
        try(var paths=Files.list(audio)) {for(Path file:paths.toList()) {
            String name=file.getFileName().toString();
            if(name.matches("[0-9a-f-]{36}\\.ogg")&&plugin.store.song(name.substring(0,36))==null)Files.deleteIfExists(file);
        }}
    }
    private void removeWork(Path work) {
        try(var paths=Files.walk(work)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        catch(IOException ignored){plugin.getLogger().warning("Could not remove temporary import folder: "+work.getFileName());}
    }
    @Override public void close() {closed=true;worker.shutdownNow();try{worker.awaitTermination(5000,TimeUnit.MILLISECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
}
