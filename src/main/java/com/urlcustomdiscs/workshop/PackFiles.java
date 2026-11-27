package com.urlcustomdiscs.workshop;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Function;
import java.util.zip.*;

final class PackFiles {
    static final String MANIFEST="assets/discworkshop/library.json";
    record Manifest(String token,Set<String> songs,int channels) {}
    record Snapshot(String hash,String token,Set<String> songs,String otherFingerprint,long otherBytes,int channels) {}
    static Path build(Path destination,String token,Map<String,LibraryStore.Song> songs,
                      Function<String,Path> audio,WorkshopConfig config) throws IOException {
        Files.createDirectories(destination.getParent());
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(destination));
            InputStream source=PackFiles.class.getResourceAsStream("/base-pack.zip")) {
            if(source==null)throw new IOException("Bundled workshop assets are missing.");
            try(ZipInputStream base=new ZipInputStream(source)) {
                ZipEntry entry;while((entry=base.getNextEntry())!=null) {
                    if(!entry.isDirectory())put(zip,entry.getName(),base.readAllBytes());
                }
            }
            JsonObject sounds=new JsonObject();
            for(String id:new TreeSet<>(songs.keySet())) {
                UUID.fromString(id);
                JsonObject sound=new JsonObject();sound.addProperty("name","discworkshop:music/"+id);
                sound.addProperty("stream",true);sound.addProperty("attenuation_distance",config.radius);
                JsonArray list=new JsonArray();list.add(sound);
                JsonObject event=new JsonObject();event.add("sounds",list);
                for(int channel=0;channel<config.channels;channel++)sounds.add(soundEvent(id,channel),event);
                Path file=audio.apply(id);if(!Files.isRegularFile(file))throw new IOException("Missing source audio: "+id);
                zip.putNextEntry(entry("assets/discworkshop/sounds/music/"+id+".ogg"));Files.copy(file,zip);zip.closeEntry();
            }
            put(zip,"assets/discworkshop/sounds.json",LibraryStore.JSON.toJson(sounds).getBytes(StandardCharsets.UTF_8));
            put(zip,MANIFEST,LibraryStore.JSON.toJson(new Manifest(token,Set.copyOf(songs.keySet()),config.channels)).getBytes(StandardCharsets.UTF_8));
        }
        return destination;
    }
    static String soundEvent(String id,int channel) { return "music/"+id+"/channel_"+channel; }
    static String soundKey(String id,int channel) { return "discworkshop:"+soundEvent(id,channel); }
    static void refreshAssets(Path export) throws IOException {
        byte[] base;
        try(InputStream in=PackFiles.class.getResourceAsStream("/base-pack.zip")){if(in==null)throw new IOException("Missing bundled workshop assets");base=in.readAllBytes();}
        String hash=HexFormat.of().formatHex(messageDigest("SHA-256").digest(base));Path receipt=export.resolveSibling(".assets-sha256");
        if(Files.isRegularFile(receipt)&&Files.readString(receipt).strip().equals(hash))return;
        Path pending=Files.createTempFile(export.getParent(),".assets-refresh-",".zip");
        try {
            try(ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(pending));ZipInputStream bundled=new ZipInputStream(new ByteArrayInputStream(base));ZipFile previous=new ZipFile(export.toFile())) {
                ZipEntry e;while((e=bundled.getNextEntry())!=null)if(!e.isDirectory())put(out,e.getName(),bundled.readAllBytes());
                for(ZipEntry old:previous.stream().filter(e2->!e2.isDirectory()&&dynamic(e2.getName())).toList()) {
                    out.putNextEntry(entry(old.getName()));try(InputStream in=previous.getInputStream(old)){in.transferTo(out);}out.closeEntry();
                }
            }
            LibraryStore.move(pending,export);LibraryStore.atomic(receipt,hash.getBytes(StandardCharsets.US_ASCII));
        } finally {Files.deleteIfExists(pending);}
    }
    static void checkBudget(Path candidate,Snapshot existing,WorkshopConfig config) throws IOException {
        long other=existing==null?config.reserve:existing.otherBytes();
        if(other+Files.size(candidate)>config.maxMerged)throw new IOException("This song would exceed the combined resource pack size limit. Delete unused songs or ask an admin to increase hosting capacity.");
    }
    private static ZipEntry entry(String name) { ZipEntry e=new ZipEntry(name);e.setTime(0);return e; }
    private static void put(ZipOutputStream zip,String name,byte[] bytes) throws IOException {
        zip.putNextEntry(entry(name));zip.write(bytes);zip.closeEntry();
    }
    static boolean dynamic(String name) {
        return name.equals(MANIFEST)||name.equals("assets/discworkshop/sounds.json")||name.startsWith("assets/discworkshop/sounds/music/");
    }
    static Snapshot inspect(Path file,String expectedHash) throws IOException {
        String hash=digest(file,"SHA-1");if(expectedHash!=null&&!expectedHash.equalsIgnoreCase(hash))throw new IOException("Merged pack changed while checking it.");
        try(ZipFile zip=new ZipFile(file.toFile())) {
            ZipEntry manifest=zip.getEntry(MANIFEST);if(manifest==null)return null;
            if(manifest.getSize()>2_000_000)throw new IOException("Oversized music manifest");
            Manifest info;
            try(Reader reader=new InputStreamReader(zip.getInputStream(manifest),StandardCharsets.UTF_8)) {
                info=LibraryStore.JSON.fromJson(reader,Manifest.class);
            }
            if(info==null||info.token()==null||info.songs()==null||info.channels()<1||info.channels()>64)throw new IOException("Invalid music manifest");
            for(String id:info.songs()) {
                UUID.fromString(id);if(zip.getEntry("assets/discworkshop/sounds/music/"+id+".ogg")==null)throw new IOException("Merged pack is missing song audio");
            }
            MessageDigest fingerprint=messageDigest("SHA-256");long musicBytes=0;
            var entries=zip.stream().filter(e->!e.isDirectory()).sorted(Comparator.comparing(ZipEntry::getName)).toList();
            for(ZipEntry e:entries) {
                if(!e.getName().startsWith("assets/discworkshop/"))continue;
                musicBytes+=Math.max(0,e.getCompressedSize())+e.getName().getBytes(StandardCharsets.UTF_8).length*2L+76;
            }
            for(ZipEntry e:entries)if(!dynamic(e.getName())) {
                fingerprint.update((e.getName()+"\0"+e.getSize()+"\0"+e.getCrc()+"\n").getBytes(StandardCharsets.UTF_8));
            }
            // Recheck the file after inspection so a publication race cannot mislabel its contents.
            if(!hash.equals(digest(file,"SHA-1")))throw new IOException("Merged pack changed during inspection.");
            return new Snapshot(hash,info.token(),Set.copyOf(info.songs()),HexFormat.of().formatHex(fingerprint.digest()),
                Math.max(0,Files.size(file)-musicBytes),info.channels());
        }
    }
    static String digest(Path file,String algorithm) throws IOException {
        MessageDigest digest=messageDigest(algorithm);try(InputStream in=Files.newInputStream(file)) {
            byte[] bytes=new byte[65536];int n;while((n=in.read(bytes))!=-1)digest.update(bytes,0,n);
        }return HexFormat.of().formatHex(digest.digest());
    }
    private static MessageDigest messageDigest(String algorithm) {
        try{return MessageDigest.getInstance(algorithm);}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
