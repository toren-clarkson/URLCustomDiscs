package com.urlcustomdiscs.workshop;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Native yt-dlp + FFmpeg pipeline, with validated metadata and bounded processes. */
final class AudioImporter {
    static final String AUDIO_FORMAT="bestaudio/best";
    record Result(String id,String title,double seconds) {}
    record AttemptReport(String stage,int exit,boolean cookies,String code,List<String> signals) {}
    static final class ToolFailure extends IOException {
        final AttemptReport report;
        ToolFailure(String message,AttemptReport report){super(message);this.report=report;}
    }
    @FunctionalInterface interface Attempt {Result run(Path directory,Path cookies)throws Exception;}
    static List<String> metadataCommand(List<String> base,String id) {
        List<String> info=new ArrayList<>(base);
        info.addAll(List.of("--skip-download","--dump-single-json","--format",AUDIO_FORMAT,"--","https://www.youtube.com/watch?v="+id));return info;
    }
    static Result formatFallback(Path work,Path cookies,Consumer<String> progress,Attempt attempt,List<AttemptReport> reports)throws Exception {
        try{return attempt.run(work,cookies);}catch(ToolFailure first) {
            reports.add(first.report);
            if(cookies==null||!Set.of("NO_AUDIO_FORMAT","YOUTUBE_EXTRACTOR_ERROR","YOUTUBE_TOKEN_REQUIRED").contains(first.report.code())
                ||!Set.of("YouTube metadata","audio download").contains(first.report.stage()))throw first;
            progress.accept("No usable audio with the cookie session. Retrying once as a guest.");
            Path guest=Files.createDirectory(work.resolve("guest-retry"));
            try {
                Result result=attempt.run(guest,null);
                Files.move(guest.resolve("audio.ogg"),work.resolve("audio.ogg"),StandardCopyOption.REPLACE_EXISTING);
                return result;
            } catch(ToolFailure last){reports.add(last.report);throw last;}
        }
    }
    static Result direct(String url,Path work,NativeTools.Tools tools,int maxSeconds,long maxSource,long maxAudio,int timeout,Consumer<String> progress) throws Exception {
        progress.accept("Downloading the audio file.");
        Path source=AudioSource.download(url,work,maxSource,timeout);
        return convert(source,"Custom song",work,tools,maxSeconds,maxSource,maxAudio,timeout,progress);
    }
    static Result convert(Path source,String title,Path work,NativeTools.Tools tools,int maxSeconds,long maxSource,long maxAudio,int timeout,Consumer<String> progress) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout);
        Path output=work.resolve("convert.log"),errors=work.resolve("convert-errors.log"),probe=work.resolve("direct-probe.json");
        run(List.of(tools.ffprobe(),"-v","error","-protocol_whitelist","file,pipe","-format_whitelist","aac,aiff,ape,asf,flac,matroska,webm,mov,mp3,ogg,wav,wv","-show_entries","format=duration","-of","json",source.toString()),probe,errors,deadline,work,maxSource+maxAudio+16*1024*1024,false,"audio inspection");
        double seconds=JsonParser.parseString(Files.readString(probe)).getAsJsonObject().getAsJsonObject("format").get("duration").getAsDouble();
        if(!Double.isFinite(seconds)||seconds<=0||seconds>maxSeconds)throw new IOException("Choose an audio file no longer than "+maxSeconds+" seconds.");
        progress.accept("Converting audio for Minecraft.");
        Path converted=work.resolve("audio.ogg");
        run(List.of(tools.ffmpeg(),"-nostdin","-hide_banner","-loglevel","error","-y","-protocol_whitelist","file,pipe","-format_whitelist","aac,aiff,ape,asf,flac,matroska,webm,mov,mp3,ogg,wav,wv","-i",source.toString(),"-vn","-ac","1","-ar","48000","-c:a","libvorbis","-q:a","4","-t",Integer.toString(maxSeconds+1),converted.toString()),output,errors,deadline,work,maxSource+maxAudio+16*1024*1024,false,"FFmpeg conversion");
        if(!Files.isRegularFile(converted)||Files.size(converted)>maxAudio)throw new IOException("Converted song exceeds the audio size limit.");
        return new Result("",title,seconds);
    }
    static Result download(String id, Path work, NativeTools.Tools tools, Path cookies, int maxSeconds,
        long maxSource, long maxAudio, int timeout, Consumer<String> progress) throws Exception {
        return download(id,work,tools,cookies,maxSeconds,maxSource,maxAudio,timeout,progress,report->{});
    }
    static Result download(String id, Path work, NativeTools.Tools tools, Path cookies, int maxSeconds,
        long maxSource,long maxAudio,int timeout,Consumer<String> progress,Consumer<AttemptReport> diagnosticLog)throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout);
        List<AttemptReport> reports=new ArrayList<>();boolean success=false;
        try {
            Result result=formatFallback(work,cookies,progress,(directory,authentication)->downloadAttempt(id,directory,tools,authentication,maxSeconds,maxSource,maxAudio,deadline,progress),reports);
            success=true;return result;
        } finally {
            for(AttemptReport report:reports)diagnosticLog.accept(report);
            try {
                Map<String,Object> diagnostic=new LinkedHashMap<>();diagnostic.put("time",java.time.Instant.now().toString());
                diagnostic.put("pluginVersion","3.0.3");diagnostic.put("audioExtractionSucceeded",success);diagnostic.put("attemptFailures",reports);
                diagnostic.put("note","Only fixed diagnostic labels. No cookies, URLs, headers, or raw subprocess output.");
                LibraryStore.atomic(work.getParent().resolve("diagnostics/last-youtube-import.json"),LibraryStore.JSON.toJson(diagnostic).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch(IOException ignored){/* Import result must not depend on optional diagnostics. */}
        }
    }
    private static Result downloadAttempt(String id,Path work,NativeTools.Tools tools,Path cookies,int maxSeconds,
        long maxSource,long maxAudio,long deadline,Consumer<String> progress)throws Exception {
        List<String> base = new ArrayList<>(List.of(tools.downloader(), "--ignore-config", "--no-cache-dir", "--no-playlist",
            "--no-colors", "--no-progress", "--socket-timeout", "20", "--retries", "2", "--extractor-retries", "2",
            "--js-runtimes", "deno:"+tools.deno()));
        if(cookies!=null)base.addAll(List.of("--cookies",cookies.toAbsolutePath().toString()));
        Path metadata=work.resolve("metadata.json"), errors=work.resolve("errors.log"), output=work.resolve("download.log");
        progress.accept(cookies==null?"Reading the YouTube video…":"Reading YouTube using the server's cookie file…");
        List<String> info = metadataCommand(base,id);
        run(info,metadata,errors,deadline,work,maxSource+16*1024*1024,cookies!=null,"YouTube metadata");
        if (Files.size(metadata)>8*1024*1024) throw new IOException("Video metadata exceeds the server limit.");
        JsonObject data;
        try (Reader reader=Files.newBufferedReader(metadata)) { data=JsonParser.parseReader(reader).getAsJsonObject(); }
        if (!data.has("id") || !id.equals(data.get("id").getAsString())) throw new IOException("YouTube returned a different video.");
        String live=data.has("live_status") && !data.get("live_status").isJsonNull() ? data.get("live_status").getAsString() : "";
        if ((data.has("is_live") && !data.get("is_live").isJsonNull() && data.get("is_live").getAsBoolean())
            || Set.of("is_live","is_upcoming","post_live").contains(live)) throw new IOException("Live streams and premieres are not supported.");
        double duration=data.has("duration") && !data.get("duration").isJsonNull() ? data.get("duration").getAsDouble() : Double.NaN;
        if (!Double.isFinite(duration) || duration<=0 || duration>maxSeconds) throw new IOException("Choose a video no longer than "+maxSeconds/60+" minutes.");
        progress.accept("Downloading the audio…");
        List<String> download=new ArrayList<>(base);
        download.addAll(List.of("--load-info-json",metadata.toString(),"--format",AUDIO_FORMAT, "--max-filesize",Long.toString(maxSource),
            "--concurrent-fragments","1","--output",work.resolve("source.%(ext)s").toString()));
        run(download,output,errors,deadline,work,maxSource+16*1024*1024,cookies!=null,"audio download");
        Path source;
        try (var files=Files.list(work)) {
            source=files.filter(p -> p.getFileName().toString().startsWith("source.") && !p.toString().endsWith(".part")
                && !p.toString().endsWith(".ytdl") && Files.isRegularFile(p)).findFirst()
                .orElseThrow(() -> new IOException("YouTube did not return an audio file; it may exceed the size limit."));
        }
        if (Files.size(source)>maxSource) throw new IOException("Source audio exceeds the download size limit.");
        Path converted=work.resolve("audio.ogg");
        progress.accept("Converting audio for Minecraft…");
        run(List.of(tools.ffmpeg(),"-nostdin","-hide_banner","-loglevel","error","-y","-i",source.toString(),
            "-vn","-ac","1","-ar","48000","-c:a","libvorbis","-q:a","4","-t",Integer.toString(maxSeconds+1),converted.toString()),
            output,errors,deadline,work,maxSource+maxAudio+16*1024*1024,cookies!=null,"FFmpeg conversion");
        if (!Files.isRegularFile(converted) || Files.size(converted)>maxAudio) throw new IOException("Converted song exceeds the audio size limit.");
        Path probe=work.resolve("probe.json");
        run(List.of(tools.ffprobe(),"-v","error","-show_entries","format=duration","-of","json",converted.toString()),probe,errors,deadline,work,maxSource+maxAudio+16*1024*1024,cookies!=null,"audio inspection");
        JsonObject result=JsonParser.parseString(Files.readString(probe)).getAsJsonObject();
        double seconds=result.getAsJsonObject("format").get("duration").getAsDouble();
        if (!Double.isFinite(seconds) || seconds<=0 || seconds>maxSeconds) throw new IOException("Converted song exceeds the duration limit.");
        String title=data.has("title") ? data.get("title").getAsString() : id;
        title=title.replaceAll("[\\p{Cc}\\p{Cf}]", "");
        if(title.length()>120) title=title.substring(0,120);
        return new Result(id,title,seconds);
    }
    private static void run(List<String> command, Path output, Path errors, long deadline, Path work, long maxBytes, boolean authenticated) throws Exception {
        run(command,output,errors,deadline,work,maxBytes,authenticated,"audio tool");
    }
    private static void run(List<String> command, Path output, Path errors, long deadline, Path work, long maxBytes, boolean authenticated, String stage) throws Exception {
        if(System.nanoTime()>deadline)throw new IOException("Import timed out. Try again shortly.");
        Process process=new ProcessBuilder(command).redirectOutput(output.toFile()).redirectError(errors.toFile()).start();
        try {
            while (!process.waitFor(250,TimeUnit.MILLISECONDS)) {
                if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if(System.nanoTime()>deadline) throw new IOException("Import timed out. Try a shorter video.");
                long total=0;
                try(var files=Files.list(work)) { for(Path p:files.filter(Files::isRegularFile).toList())total+=Files.size(p); }
                if(total>maxBytes || Files.size(output)>Math.max(maxBytes,8*1024*1024) || Files.size(errors)>1024*1024)
                    throw new IOException("Audio download exceeded the server size limit.");
            }
            if(process.exitValue()!=0) {
                String error;
                try(var file=new java.io.RandomAccessFile(errors.toFile(),"r")) {
                    byte[] head=new byte[(int)Math.min(16000,file.length())];file.readFully(head);
                    file.seek(Math.max(head.length,file.length()-16000));byte[] tail=new byte[(int)(file.length()-file.getFilePointer())];file.readFully(tail);
                    error=new String(head,java.nio.charset.StandardCharsets.UTF_8)+"\n"+new String(tail,java.nio.charset.StandardCharsets.UTF_8);
                }
                // Classify privately; only fixed messages are returned, never fragments of stderr.
                throw failure(error,authenticated,stage,process.exitValue());
            }
        } finally {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            if(process.isAlive()) { process.destroyForcibly(); process.waitFor(5,TimeUnit.SECONDS); }
        }
    }
    static ToolFailure failure(String raw, boolean authenticated, String stage, int exit) {
        String text=raw.toLowerCase(Locale.ROOT), code, hint;
        List<String> signals=new ArrayList<>();
        if(has(text,"signature solving failed","signature extraction failed","challenge solving failed","n challenge solving failed","nsig extraction failed"))signals.add("JS_CHALLENGE_FAILED");
        if(has(text,"no supported javascript runtime","javascript runtime not found","deno not found","unable to find deno"))signals.add("JS_RUNTIME_UNAVAILABLE");
        if(has(text,"yt-dlp-ejs","challenge solver script","external javascript"))signals.add("EJS_COMPONENT_WARNING");
        if(has(text,"po token","po_token"))signals.add("PO_TOKEN_WARNING");
        if(has(text,"sabr"))signals.add("SABR_WARNING");
        if(has(text,"cookies are no longer valid","cookies have expired","cookies expired","invalid cookie","failed to load cookies","does not look like a netscape")) {
            code="COOKIES_REJECTED";hint="The tool reported invalid or expired cookies. Upload a fresh Netscape export.";
        } else if(has(text,"not a bot","confirm you're not a bot","confirm you’re not a bot")) {
            code="YOUTUBE_BOT_CHALLENGE";hint=authenticated?"YouTube still challenges this server despite the cookie file. Re-exporting alone may not fix it.":"YouTube challenged this server. Optional cookies.txt authentication or a different download backend may help.";
        } else if(has(text,"sign in to confirm your age","age-restricted","age restricted")) {
            code="VIDEO_AGE_RESTRICTED";hint="YouTube requires age verification for this video.";
        } else if(has(text,"video unavailable","video is unavailable","private video","this video is private","members-only","has been removed","not available in your country","copyright")) {
            code="VIDEO_UNAVAILABLE";hint="YouTube reported that this video is unavailable or restricted.";
        } else if(has(text,"po token","po_token")) {
            code="YOUTUBE_TOKEN_REQUIRED";hint="The downloader reported a missing or rejected YouTube proof-of-origin token. Cookies alone may not solve this.";
        } else if(has(text,"signature solving failed","signature extraction failed","unable to extract signature","no supported javascript runtime","challenge solving failed","nsig extraction failed","yt-dlp-ejs")) {
            code="YOUTUBE_EXTRACTOR_ERROR";hint="The downloader's YouTube JavaScript/token extraction failed. Its extraction support may need updating.";
        } else if(has(text,"requested format is not available","no video formats found","only images are available")) {
            code="NO_AUDIO_FORMAT";hint="The downloader could not obtain a usable audio format.";
        } else if(has(text,"http error 429","too many requests","rate limit")) {
            code="YOUTUBE_RATE_LIMITED";hint="The request was rate limited. Wait before retrying.";
        } else if(has(text,"http error 403","403 forbidden","403: forbidden")) {
            code="DOWNLOAD_FORBIDDEN";hint="The remote server refused this request with HTTP 403. This does not by itself prove that the cookie export is wrong.";
        } else if(has(text,"ssl","certificate","timed out","temporary failure in name resolution","name or service not known","failed to resolve","network is unreachable","connection refused","could not resolve host","connection reset")) {
            code="NETWORK_ERROR";hint="The tool reported a network, DNS, TLS, or connection failure.";
        } else if(stage.equals("FFmpeg conversion")) {
            code="AUDIO_CONVERSION_FAILED";hint="FFmpeg could not convert the downloaded audio; this is not automatically a YouTube login failure.";
        } else if(stage.equals("audio inspection")) {
            code="AUDIO_INSPECTION_FAILED";hint="ffprobe could not inspect the converted audio.";
        } else {
            code="IMPORT_TOOL_FAILED";hint="The tool failed for an unclassified reason. Raw diagnostics were kept private.";
        }
        return new ToolFailure("["+code+"] Stage: "+stage+"; exit="+exit+"; cookies="+(authenticated?"enabled":"disabled")+". "+hint+
            (signals.isEmpty()?"":" Signals: "+String.join(", ",signals)+"."),new AttemptReport(stage,exit,authenticated,code,List.copyOf(signals)));
    }
    private static boolean has(String text, String... candidates) {for(String candidate:candidates)if(text.contains(candidate))return true;return false;}
}
