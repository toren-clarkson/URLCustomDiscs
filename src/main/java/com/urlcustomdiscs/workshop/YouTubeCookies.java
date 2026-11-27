package com.urlcustomdiscs.workshop;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.*;

/** Optional owner-supplied credentials. Snapshot per import: yt-dlp never rewrites the original export. */
final class YouTubeCookies {
    private final Path root;
    private final String setting;
    YouTubeCookies(Path root, String setting) { this.root=root; this.setting=setting.strip(); }
    private Path source() {
        if(setting.isEmpty())return null;
        Path path=Path.of(setting.equalsIgnoreCase("auto")?"cookies.txt":setting);
        return (path.isAbsolute()?path:root.resolve(path)).normalize();
    }
    String status() {
        Path file=source();
        return file==null?"disabled":Files.isRegularFile(file)?"cookie file present":setting.equalsIgnoreCase("auto")?"guest (no cookies.txt)":"configured cookie file missing";
    }
    Path snapshot(Path work) throws IOException {
        Path file=source();
        if(file==null)return null;
        if(!Files.exists(file) && setting.equalsIgnoreCase("auto"))return null;
        if(!Files.isRegularFile(file) || !Files.isReadable(file))throw new IOException("YouTube cookie file is missing or unreadable. Upload cookies.txt into plugins/URLCustomDiscs, or fix youtube.cookies-file.");
        if(Files.size(file)>1024*1024)throw new IOException("YouTube cookie file exceeds 1 MiB. Export cookies for youtube.com only.");
        String contents=Files.readString(file,StandardCharsets.UTF_8);
        if(contents.startsWith("\uFEFF"))contents=contents.substring(1);
        String[] lines=contents.split("\\R");
        if(lines.length==0 || !(lines[0].equals("# Netscape HTTP Cookie File") || lines[0].equals("# HTTP Cookie File")))
            throw new IOException("YouTube cookies must be a Netscape cookies.txt export, not JSON, a password, or an API key. See COOKIE_SETUP.md.");
        List<String> safe=new ArrayList<>(List.of("# Netscape HTTP Cookie File"));
        int count=0;boolean unexpired=false;long now=Instant.now().getEpochSecond();
        for(String raw:lines) {
            if(raw.isBlank() || (raw.startsWith("#") && !raw.startsWith("#HttpOnly_")))continue;
            String line=raw.startsWith("#HttpOnly_")?raw.substring(10):raw;
            String[] fields=line.split("\t",-1);
            if(fields.length!=7)throw new IOException("Invalid Netscape cookie file. Re-export youtube.com cookies; cookie contents were not logged.");
            String domain=fields[0].toLowerCase(Locale.ROOT);
            if(domain.startsWith("."))domain=domain.substring(1);
            // Do not pass unrelated browser/account cookies to the downloader.
            if(!domain.equals("youtube.com") && !domain.endsWith(".youtube.com"))continue;
            long expires;
            try { expires=Long.parseLong(fields[4].isEmpty()?"0":fields[4]); }
            catch(NumberFormatException e) {throw new IOException("Invalid cookie expiry field. Re-export youtube.com cookies.");}
            if(!Set.of("TRUE","FALSE").contains(fields[1]) || !Set.of("TRUE","FALSE").contains(fields[3])
                || !fields[2].startsWith("/") || fields[5].isEmpty() || expires<0)
                throw new IOException("Invalid YouTube cookie file. Re-export youtube.com cookies.");
            safe.add(raw);count++;if(expires==0 || expires>now)unexpired=true;
        }
        if(count==0)throw new IOException("Cookie export contains no youtube.com cookies. Sign into YouTube and export cookies for that site.");
        if(!unexpired)throw new IOException("All exported YouTube cookies have expired. Sign into YouTube and upload a fresh cookies.txt.");
        Path copy=work.resolve(".youtube-cookies-private.txt");
        if(Files.getFileStore(work).supportsFileAttributeView("posix"))
            Files.createFile(copy,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        else Files.createFile(copy);
        Files.writeString(copy,String.join("\n",safe)+"\n",StandardCharsets.UTF_8);
        return copy;
    }
}
