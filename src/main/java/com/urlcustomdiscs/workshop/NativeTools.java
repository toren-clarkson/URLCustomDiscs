package com.urlcustomdiscs.workshop;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import org.bukkit.configuration.file.FileConfiguration;

/** Installs standalone executables inside the plugin folder. No Python, pip, shell, or admin rights. */
final class NativeTools {
    record Tools(String downloader, String ffmpeg, String ffprobe, String deno) {}
    private final Path directory;
    private final Map<String, String> overrides = new HashMap<>();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final JsonObject manifest;
    private volatile Tools installed;

    NativeTools(Path root, FileConfiguration config) throws IOException {
        directory = root.resolve("tools");
        Files.createDirectories(directory);
        for (String tool : List.of("yt-dlp", "ffmpeg", "ffprobe", "deno")) overrides.put(tool, config.getString("tools."+tool, "auto"));
        try (InputStream in = getClass().getResourceAsStream("/native-tools.json")) {
            if (in == null) throw new IOException("Missing bundled native tools manifest");
            manifest = JsonParser.parseReader(new InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    String summary() {
        String platform=platform();JsonObject assets=manifest.has(platform)?manifest.getAsJsonObject(platform):null;
        List<String> values=new ArrayList<>();values.add("platform="+platform);
        for(String tool:List.of("yt-dlp","ffmpeg","ffprobe","deno"))values.add(tool+"="+
            (!overrides.get(tool).equalsIgnoreCase("auto")?"custom executable":assets==null?"unsupported":assets.getAsJsonObject(tool).get("version").getAsString()));
        return String.join("; ",values);
    }
    synchronized Tools ensure(Consumer<String> progress) throws Exception {
        if (installed != null) return installed;
        String platform = platform();
        if (!manifest.has(platform)) throw new IOException("Automatic audio tools are not available for " + platform + ". Admin: set tools executable paths in config.yml.");
        JsonObject assets = manifest.getAsJsonObject(platform);
        Map<String, String> paths = new HashMap<>();
        for (String tool : List.of("yt-dlp", "ffmpeg", "ffprobe", "deno")) {
            String override = overrides.get(tool);
            if (!override.equalsIgnoreCase("auto")) { paths.put(tool, override); continue; }
            JsonObject asset = assets.getAsJsonObject(tool);
            String version = asset.get("version").getAsString();
            boolean windows = platform.startsWith("windows-");
            Path target = directory.resolve(platform+"-"+version).resolve(tool+(windows ? ".exe" : ""));
            Path receipt = target.resolveSibling(target.getFileName()+".sha256");
            if (Files.isRegularFile(target) && Files.isRegularFile(receipt)
                && digest(target).equals(Files.readString(receipt).strip())) {
                paths.put(tool, target.toAbsolutePath().toString()); continue;
            }
            progress.accept("First-use setup: downloading " + tool + " automatically. This can take a minute; your disc is safe.");
            Files.createDirectories(target.getParent());
            Path download = target.resolveSibling(tool+".download");
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(asset.get("url").getAsString()))
                    .timeout(Duration.ofMinutes(4)).header("User-Agent", "URLCustomDiscs-Workshop/3.0.3").GET().build();
                HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream in = response.body()) {
                    if (response.statusCode() != 200) throw new IOException("Could not download " + tool + " (HTTP " + response.statusCode()+"). The host must allow outgoing HTTPS to GitHub.");
                    boundedCopy(in, download, 200L*1024*1024);
                }
                String expected = asset.has("sha256") ? asset.get("sha256").getAsString() : "";
                if (!expected.isBlank() && !expected.equals(digest(download))) throw new IOException(tool+" download failed its SHA-256 integrity check.");
                String format = asset.get("format").getAsString();
                Path staging = target.resolveSibling(tool+".installing");
                try {
                    if (format.equals("gzip")) {
                        try (InputStream in = new GZIPInputStream(Files.newInputStream(download))) { boundedCopy(in, staging, 250L*1024*1024); }
                    } else if (format.equals("zip")) {
                        boolean found = false;
                        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(download))) {
                            ZipEntry entry;
                            while ((entry=in.getNextEntry())!=null) {
                                if (!entry.isDirectory() && entry.getName().equals(tool+(windows ? ".exe" : ""))) {
                                    boundedCopy(in, staging, 250L*1024*1024); found=true; break;
                                }
                            }
                        }
                        if (!found) throw new IOException("Downloaded archive is missing " + tool);
                    } else Files.copy(download, staging, StandardCopyOption.REPLACE_EXISTING);
                    if (!windows && !staging.toFile().setExecutable(true, true)) throw new IOException("The server won't allow " + tool + " to run from the plugin folder.");
                    Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING);
                    Files.writeString(receipt, digest(target));
                } finally { Files.deleteIfExists(staging); }
            } finally { Files.deleteIfExists(download); }
            paths.put(tool, target.toAbsolutePath().toString());
        }
        installed = new Tools(paths.get("yt-dlp"), paths.get("ffmpeg"), paths.get("ffprobe"), paths.get("deno"));
        return installed;
    }
    static String platform() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        String family = os.contains("win") ? "windows" : os.contains("mac") ? "macos" : os.contains("linux") ? "linux" : os;
        String cpu = Set.of("amd64", "x86_64").contains(arch) ? "x64" : Set.of("aarch64", "arm64").contains(arch) ? "arm64" : arch;
        return family+"-"+cpu;
    }
    static void boundedCopy(InputStream in, Path target, long max) throws IOException {
        try (OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[65536]; int n; long total=0;
            while ((n=in.read(buffer))!=-1) {
                total+=n; if (total>max) throw new IOException("Tool download/archive exceeds the size limit.");
                out.write(buffer,0,n);
            }
        }
    }
    static String digest(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in=Files.newInputStream(path)) {
                byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
