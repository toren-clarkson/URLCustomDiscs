package com.urlcustomdiscs.workshop;

import com.google.gson.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Copy-on-write transactions: publish memory only after the atomic disk write succeeds. */
final class LibraryStore {
    static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    record Song(String id,String title,double seconds,String owner,int slot,String source,long created,long lastPlayed) {
        Song played(long now) { return new Song(id,title,seconds,owner,slot,source,created,now); }
    }
    record Account(String name,List<String> slots,long lastEdit,boolean autoUpdate,Set<String> notified,List<String> notices) {}
    record State(int schema,Map<String,Song> songs,Map<String,Account> accounts) {}
    private final Path file;
    final WorkshopConfig config;
    private volatile State state;
    LibraryStore(Path root,WorkshopConfig config) throws IOException {
        this.config=config; file=root.resolve("library.json"); Files.createDirectories(root);
        if(Files.isRegularFile(file)) {
            try { State loaded=JSON.fromJson(Files.readString(file),State.class);validate(loaded);state=new State(loaded.schema(),Map.copyOf(loaded.songs()),Map.copyOf(loaded.accounts())); }
            catch(Exception e) { throw new IOException("Cannot read library.json; restore a backup before starting the workshop.",e); }
        } else state=new State(1,Map.of(),Map.of());
    }
    private void validate(State s) throws IOException {
        if(s==null || s.schema()!=1 || s.songs()==null || s.accounts()==null)throw new IOException("Invalid library schema");
        for(var e:s.songs().entrySet()) {
            Song song=e.getValue(); UUID.fromString(song.id()); UUID.fromString(song.owner());
            if(!e.getKey().equals(song.id()) || song.title()==null || !Double.isFinite(song.seconds()) || song.seconds()<=0 || song.slot()<0)
                throw new IOException("Invalid song entry");
            Account owner=s.accounts().get(song.owner());
            if(owner==null || song.slot()>=owner.slots().size() || !song.id().equals(owner.slots().get(song.slot())))throw new IOException("Orphan song slot");
        }
        for(var e:s.accounts().entrySet()) {
            UUID.fromString(e.getKey()); Account a=e.getValue();
            if(a.name()==null || a.slots()==null || a.notified()==null || a.notices()==null)throw new IOException("Invalid player entry");
            for(int slot=0;slot<a.slots().size();slot++) {
                String id=a.slots().get(slot); if(id.isEmpty())continue; Song song=s.songs().get(id);
                if(song==null || !e.getKey().equals(song.owner()) || slot!=song.slot())throw new IOException("Invalid slot reference");
            }
        }
    }
    Map<String,Song> songs() { return state.songs(); }
    Song song(String id) { return id==null?null:state.songs().get(id); }
    Account account(UUID owner,String name) {
        Account a=state.accounts().get(owner.toString());
        if(a==null)return new Account(name,Collections.nCopies(config.slots,""),0,config.autoUpdate,Set.of(),List.of());
        if(a.slots().size()>=config.slots)return a;
        List<String> slots=new ArrayList<>(a.slots());while(slots.size()<config.slots)slots.add("");
        return new Account(a.name(),List.copyOf(slots),a.lastEdit(),a.autoUpdate(),a.notified(),a.notices());
    }
    boolean autoUpdate(UUID player) { Account a=state.accounts().get(player.toString()); return a==null?config.autoUpdate:a.autoUpdate(); }
    String slot(UUID owner,int index) { List<String> slots=account(owner,owner.toString()).slots(); return index>=0&&index<slots.size()?slots.get(index):""; }
    long waitMillis(UUID owner,long now) { long last=account(owner,owner.toString()).lastEdit(); return last==0?0:Math.max(0,last+config.cooldown-now); }
    List<Song> expired(long now) {
        return config.expiration==0?List.of():state.songs().values().stream().filter(song->now-Math.max(song.created(),song.lastPlayed())>=config.expiration).toList();
    }
    synchronized void checkImport(UUID owner,int slot,long now) throws IOException {
        if(slot<0 || slot>=config.slots)throw new IOException("This song slot is not available.");
        long wait=waitMillis(owner,now); if(wait>0)throw new IOException("Wait "+(wait/1000+1)+" seconds before creating or editing a song.");
        if(slot(owner,slot).isEmpty() && songs().size()>=config.maxSongs)throw new IOException("The server's song library is full.");
    }
    synchronized Song commit(UUID owner,String name,int slot,String expected,Song song,long now) throws IOException {
        checkImport(owner,slot,now);
        if(!Objects.equals(expected,slot(owner,slot)))throw new IOException("The song slot changed during import.");
        if(!song.owner().equals(owner.toString()) || song.slot()!=slot || state.songs().containsKey(song.id()))throw new IOException("Invalid replacement identity.");
        Map<String,Song> songs=new TreeMap<>(state.songs());Song previous=songs.remove(expected); songs.put(song.id(),song);
        Account a=account(owner,name);List<String> slots=new ArrayList<>(a.slots());slots.set(slot,song.id());
        Map<String,Account> accounts=new TreeMap<>(state.accounts());
        accounts.put(owner.toString(),new Account(name,List.copyOf(slots),now,a.autoUpdate(),a.notified(),a.notices()));
        persist(new State(1,Map.copyOf(songs),Map.copyOf(accounts)));return previous;
    }
    synchronized Song delete(UUID owner,String id,String notice) throws IOException {
        Song song=state.songs().get(id);if(song==null)return null;
        if(!owner.toString().equals(song.owner()))throw new IOException("You can manage only your own song slots.");
        Account a=account(owner,owner.toString());List<String> slots=new ArrayList<>(a.slots());slots.set(song.slot(),"");
        List<String> notices=new ArrayList<>(a.notices());if(notice!=null)notices.add(notice);
        while(notices.size()>100)notices.removeFirst();
        Map<String,Song> songs=new TreeMap<>(state.songs());songs.remove(id);
        Map<String,Account> accounts=new TreeMap<>(state.accounts());
        accounts.put(owner.toString(),new Account(a.name(),List.copyOf(slots),a.lastEdit(),a.autoUpdate(),a.notified(),List.copyOf(notices)));
        persist(new State(1,Map.copyOf(songs),Map.copyOf(accounts)));return song;
    }
    synchronized void played(String id,long now) throws IOException {
        Song song=song(id);if(song==null || now<=song.lastPlayed())return;
        Map<String,Song> songs=new TreeMap<>(state.songs());songs.put(id,song.played(now));
        persist(new State(1,Map.copyOf(songs),state.accounts()));
    }
    synchronized void toggle(UUID id,String name) throws IOException {
        Account a=account(id,name);updateAccount(id,new Account(name,a.slots(),a.lastEdit(),!a.autoUpdate(),a.notified(),a.notices()));
    }
    synchronized boolean notifyMissing(UUID id,String name,String song) throws IOException {
        Account a=account(id,name);if(a.notified().contains(song))return false;
        Set<String> notified=new LinkedHashSet<>(a.notified());notified.add(song);
        // Old tombstones need not stay forever; live song notifications never repeat.
        notified.removeIf(s->!state.songs().containsKey(s));
        updateAccount(id,new Account(name,a.slots(),a.lastEdit(),a.autoUpdate(),Set.copyOf(notified),a.notices()));return true;
    }
    synchronized List<String> takeNotices(UUID id,String name) throws IOException {
        Account a=account(id,name);if(a.notices().isEmpty())return List.of();
        updateAccount(id,new Account(name,a.slots(),a.lastEdit(),a.autoUpdate(),a.notified(),List.of()));return a.notices();
    }
    private void updateAccount(UUID id,Account a) throws IOException {
        Map<String,Account> accounts=new TreeMap<>(state.accounts());accounts.put(id.toString(),a);
        persist(new State(1,state.songs(),Map.copyOf(accounts)));
    }
    private void persist(State next) throws IOException {
        atomic(file,JSON.toJson(next).getBytes(StandardCharsets.UTF_8));state=next;
    }
    static void atomic(Path target,byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());Path pending=Files.createTempFile(target.getParent(),".workshop-",".tmp");
        try {
            Files.write(pending,bytes);try(FileChannel channel=FileChannel.open(pending,StandardOpenOption.WRITE)){channel.force(true);}
            move(pending,target);
        } finally {Files.deleteIfExists(pending);}
    }
    static void move(Path source,Path target) throws IOException {
        try { Files.move(source,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
        catch(AtomicMoveNotSupportedException e) { Files.move(source,target,StandardCopyOption.REPLACE_EXISTING); }
    }
}
