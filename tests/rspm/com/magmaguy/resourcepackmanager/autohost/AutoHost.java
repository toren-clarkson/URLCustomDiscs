package com.magmaguy.resourcepackmanager.autohost;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import com.magmaguy.resourcepackmanager.mixer.Mix;
public final class AutoHost {
    private static final UUID RESOURCE_PACK_UUID=UUID.fromString("a1b2c3d4-e5f6-4a5b-8c9d-0e1f2a3b4c5d");
    private static volatile String publishedSHA1;
    private static volatile boolean done;
    public static boolean isDone(){return done;}
    public static void sendResourcePack(Player p){if(done)p.addResourcePack(RESOURCE_PACK_UUID,"https://example.invalid/fixture/"+publishedSHA1+".zip",java.util.HexFormat.of().parseHex(Mix.getFinalSHA1()),"Local test fixture",false);}
    public static void publish(String hash){publishedSHA1=hash;done=true;for(Player p:Bukkit.getOnlinePlayers())sendResourcePack(p);}
}
