package com.urlcustomdiscs.workshop;

import com.magmaguy.resourcepackmanager.mixer.engine.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/** Uses the downloaded, unmodified official JAR, with its real pure-Java merge engine. */
public final class OfficialRspmChecks {
    static int checks;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);System.out.println("PASS "+message);}
    static void otherPack(Path file,String value)throws IOException {
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(file))){
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));zip.write("{\"pack\":{\"min_format\":[97,1],\"max_format\":[97,1],\"description\":\"Other plugin\"}}".getBytes());zip.closeEntry();
            zip.putNextEntry(new ZipEntry("assets/anotherplugin/test.txt"));zip.write(value.getBytes());zip.closeEntry();
        }
    }
    static PackFiles.Snapshot merge(Path work,String name,Path workshop,Path other)throws Exception {
        Path output=work.resolve(name);Files.createDirectories(output);
        MixOutput merged=new MixEngine(MixerLogger.SILENT,()->false).run(new MixInput(List.of(other.toFile(),workshop.toFile()),output.toFile(),output.resolve("collisions").toFile(),"combined",true));
        check(merged.mergedZip().isFile(),"Official engine produced "+name+" ZIP");
        PackFiles.Snapshot snapshot=PackFiles.inspect(merged.mergedZip().toPath(),merged.sha1Hex());
        check(snapshot!=null,"Official engine preserved workshop manifest in "+name);return snapshot;
    }
    public static void main(String[] args)throws Exception {
        Path work=Path.of(args[0]),jar=Path.of(args[1]),report=Path.of(args[2]);Files.createDirectories(work);
        try(ZipFile archive=new ZipFile(jar.toFile())) {
            String descriptor=new String(archive.getInputStream(archive.getEntry("plugin.yml")).readAllBytes());
            check(descriptor.contains("2.4.14"),"Official descriptor identifies 2.4.14");
        }
        ClassLoader loader=OfficialRspmChecks.class.getClassLoader();
        Class<?> api=Class.forName("com.magmaguy.resourcepackmanager.api.ResourcePackManagerAPI",false,loader);
        check(api.getMethod("registerLocalResourcePack",String.class,String.class,boolean.class,boolean.class,boolean.class,String.class).getReturnType()==void.class,"Registration method matches adapter");
        Class<?> host=Class.forName("com.magmaguy.resourcepackmanager.autohost.AutoHost",false,loader);
        check(host.getMethod("sendResourcePack",Player.class).getReturnType()==void.class,"Player delivery method matches adapter");
        check(host.getMethod("isDone").getReturnType()==boolean.class,"Hosting readiness getter matches adapter");
        check(host.getDeclaredField("publishedSHA1").getType()==String.class,"Published-hash field matches adapter");
        var identity=host.getDeclaredField("RESOURCE_PACK_UUID");identity.setAccessible(true);
        check(RspmBridge.PACK_ID.equals(identity.get(null)),"RSPM UUID matches delivery filter");
        Class<?> mix=Class.forName("com.magmaguy.resourcepackmanager.mixer.Mix",false,loader);
        check(mix.getMethod("getFinalResourcePack").getReturnType()==File.class&&mix.getMethod("getFinalSHA1").getReturnType()==String.class,"Merged output getters match adapter");
        WorkshopConfig config=new WorkshopConfig(new YamlConfiguration());Path other=work.resolve("other.zip");otherPack(other,"v1");
        UUID owner=UUID.randomUUID();String id=UUID.randomUUID().toString();
        var song=new LibraryStore.Song(id,"Tone",2,owner.toString(),0,"fixture:tone",System.currentTimeMillis(),0);
        Path audio=work.resolve("tone.ogg");Files.write(audio,new byte[]{'O','g','g','S',0,0,0,0});
        Path empty=PackFiles.build(work.resolve("empty.zip"),"empty",Map.of(),s->audio,config);
        Path music=PackFiles.build(work.resolve("music.zip"),"music",Map.of(id,song),s->audio,config);
        PackFiles.Snapshot baseline=merge(work,"baseline",empty,other),added=merge(work,"added",music,other);
        check(added.songs().contains(id),"Official merge retains new song identity");
        check(baseline.otherFingerprint().equals(added.otherFingerprint()),"Music-only official merge preserves other-asset fingerprint");
        otherPack(other,"v2");PackFiles.Snapshot unrelated=merge(work,"unrelated",music,other);
        check(!added.otherFingerprint().equals(unrelated.otherFingerprint()),"Unrelated official pack change is distinguishable");
        PackFiles.Snapshot removed=merge(work,"removed",empty,other);
        check(removed.songs().isEmpty(),"Next official merge removes deleted song");
        check(unrelated.otherFingerprint().equals(removed.otherFingerprint()),"Deletion-only content does not alter other assets");
        Map<String,Object> result=new LinkedHashMap<>();result.put("resourcePackManagerVersion","2.4.14");result.put("sha256",PackFiles.digest(jar,"SHA-256"));result.put("assertions",checks);result.put("scope","Official API fields/signatures and real merge engine; no live hosting/client test");
        Files.createDirectories(report.getParent());Files.writeString(report,LibraryStore.JSON.toJson(result));
        System.out.println("ALL "+checks+" OFFICIAL RSPM BINARY CHECKS PASSED");
    }
}
