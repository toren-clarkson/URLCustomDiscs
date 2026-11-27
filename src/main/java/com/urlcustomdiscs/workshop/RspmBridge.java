package com.urlcustomdiscs.workshop;

import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.bukkit.entity.Player;

/** Reflection isolates the external plugin dependency and permits precise compatibility diagnostics. */
final class RspmBridge implements PackGateway {
    static final UUID PACK_ID=UUID.fromString("a1b2c3d4-e5f6-4a5b-8c9d-0e1f2a3b4c5d");
    private final DiscWorkshop plugin;
    private final Method register,send,getFile,getHash,isDone;
    private final Field published;
    private final Map<String,PackFiles.Snapshot> snapshots=new ConcurrentHashMap<>();
    RspmBridge(DiscWorkshop plugin) throws ReflectiveOperationException {
        this.plugin=plugin;
        ClassLoader loader=plugin.getServer().getPluginManager().getPlugin("ResourcePackManager").getClass().getClassLoader();
        Class<?> api=Class.forName("com.magmaguy.resourcepackmanager.api.ResourcePackManagerAPI",true,loader);
        Class<?> host=Class.forName("com.magmaguy.resourcepackmanager.autohost.AutoHost",true,loader);
        Class<?> mix=Class.forName("com.magmaguy.resourcepackmanager.mixer.Mix",true,loader);
        register=api.getMethod("registerLocalResourcePack",String.class,String.class,boolean.class,boolean.class,boolean.class,String.class);
        send=host.getMethod("sendResourcePack",Player.class);isDone=host.getMethod("isDone");
        getFile=mix.getMethod("getFinalResourcePack");getHash=mix.getMethod("getFinalSHA1");
        published=host.getDeclaredField("publishedSHA1");published.setAccessible(true);
        Field id=host.getDeclaredField("RESOURCE_PACK_UUID");id.setAccessible(true);
        if(!PACK_ID.equals(id.get(null)))throw new ReflectiveOperationException("RSPM pack identity changed; this build needs a compatibility update.");
    }
    void register(Path path) throws ReflectiveOperationException {
        String relative=plugin.getDataFolder().getName()+"/export/DiscWorkshop.zip";
        register.invoke(null,plugin.getName(),relative,false,false,true,"");
    }
    @Override public boolean ready() {try{return (boolean)isDone.invoke(null);}catch(Exception e){return false;}}
    boolean hosted(String hash) {try{return ready()&&hash.equalsIgnoreCase((String)published.get(null));}catch(Exception e){return false;}}
    @Override public void send(Player player) throws ReflectiveOperationException { send.invoke(null,player); }
    Path output() throws ReflectiveOperationException {File f=(File)getFile.invoke(null);return f==null?null:f.toPath();}
    @Override public PackFiles.Snapshot cached(String hash) {return snapshots.get(hash);}
    @Override public PackFiles.Snapshot snapshot(String expectedHash) throws IOException {
        if(expectedHash!=null) {PackFiles.Snapshot known=snapshots.get(expectedHash);if(known!=null)return known;}
        try {
            String hash=(String)getHash.invoke(null);Path file=output();
            if(hash==null||file==null||!Files.isRegularFile(file))return null;
            if(expectedHash!=null&&!expectedHash.equalsIgnoreCase(hash))return null;
            PackFiles.Snapshot known=snapshots.get(hash);if(known!=null)return known;
            PackFiles.Snapshot result=PackFiles.inspect(file,hash);
            if(result!=null) {snapshots.put(hash,result);if(snapshots.size()>32)snapshots.keySet().removeIf(k->!k.equals(hash));}
            return result;
        } catch(ReflectiveOperationException|RuntimeException e) {throw new IOException("Cannot inspect ResourcePackManager's merged output.",e);}
    }
    PackFiles.Snapshot await(String token,long timeout) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeout);
        while(System.nanoTime()<deadline) {
            if(Thread.currentThread().isInterrupted()||!plugin.isEnabled())throw new InterruptedException();
            PackFiles.Snapshot snapshot;
            try {snapshot=snapshot(null);}catch(IOException changing){snapshot=null;}
            if(snapshot!=null&&snapshot.token().equals(token)&&hosted(snapshot.hash()))return snapshot;
            Thread.sleep(200);
        }
        throw new IOException("ResourcePackManager did not publish the music update in time. Check /rspm status; the previous song remains available.");
    }
}
