package com.urlcustomdiscs.workshop;

import org.bukkit.configuration.file.FileConfiguration;

final class WorkshopConfig {
    final int slots, maxSongs, maxSeconds, queueSize, importTimeout, channels, radius;
    final long cooldown, expiration, retryDelay, maxSong, maxSource, maxAudio, maxMerged, reserve, publicationTimeout, clientTimeout;
    final boolean autoUpdate;
    WorkshopConfig(FileConfiguration c) {
        slots = Math.clamp(c.getInt("library.slots-per-player",2),1,100);
        maxSongs = Math.clamp(c.getInt("library.max-songs",200),1,10000);
        maxSeconds = Math.clamp(c.getInt("library.max-song-seconds",300),1,3600);
        queueSize = Math.clamp(c.getInt("library.max-queued-imports",4),1,100);
        importTimeout = Math.clamp(c.getInt("library.import-timeout-seconds",240),10,1800);
        channels = Math.clamp(c.getInt("playback.simultaneous-jukeboxes",32),1,64);
        radius = Math.clamp(c.getInt("playback.radius",64),8,128);
        cooldown = seconds(c,"library.edit-cooldown-seconds",600);
        expiration = seconds(c,"library.expire-after-seconds",86400);
        retryDelay = seconds(c,"library.retry-delay-seconds",10);
        publicationTimeout = Math.max(5000,seconds(c,"resource-pack.publication-timeout-seconds",180));
        clientTimeout = Math.max(10000,seconds(c,"resource-pack.client-timeout-seconds",120));
        maxSong = positive(c,"library.max-song-bytes",8388608);
        maxSource = positive(c,"library.max-source-bytes",67108864);
        maxAudio = positive(c,"library.max-audio-bytes",33554432);
        maxMerged = positive(c,"resource-pack.max-merged-bytes",51200000);
        reserve = Math.max(0,c.getLong("resource-pack.reserved-other-bytes",8388608));
        autoUpdate = c.getBoolean("library.default-auto-update",true);
    }
    private static long positive(FileConfiguration c,String key,long fallback) {
        return Math.clamp(c.getLong(key,fallback),1,2_000_000_000L);
    }
    private static long seconds(FileConfiguration c,String key,long fallback) {
        return Math.clamp(c.getLong(key,fallback),0,31536000L)*1000L;
    }
}
