import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import com.magmaguy.resourcepackmanager.api.ResourcePackManagerAPI;
import com.magmaguy.resourcepackmanager.mixer.Mix;
import com.magmaguy.resourcepackmanager.autohost.AutoHost;

/** Test double only. Not the real RSPM plugin and never included in release artifacts. */
public final class ResourcePackManagerFixture extends JavaPlugin {
    String seen="";Path root;
    @Override public void onEnable(){root=getDataFolder().toPath();try{Files.createDirectories(root);}catch(IOException e){throw new IllegalStateException(e);}Bukkit.getScheduler().runTaskTimer(this,this::watch,5,5);}
    String digest(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(p)));}
    void watch(){try{
        if(ResourcePackManagerAPI.sources.isEmpty()||Files.exists(root.resolve("pause")))return;
        Path source=getDataFolder().toPath().getParent().resolve(ResourcePackManagerAPI.sources.values().iterator().next());
        String other=Files.exists(root.resolve("other.txt"))?Files.readString(root.resolve("other.txt")):"unrelated-plugin-v1";
        String identity=digest(source)+other;if(identity.equals(seen))return;
        Path pending=root.resolve("merged.pending.zip"),output=root.resolve("merged.zip");
        try(ZipInputStream in=new ZipInputStream(Files.newInputStream(source));ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(pending))){
            ZipEntry entry;while((entry=in.getNextEntry())!=null)if(!entry.isDirectory()){ZipEntry e=new ZipEntry(entry.getName());e.setTime(0);out.putNextEntry(e);in.transferTo(out);out.closeEntry();}
            ZipEntry e=new ZipEntry("assets/unrelated/test.txt");e.setTime(0);out.putNextEntry(e);out.write(other.getBytes(java.nio.charset.StandardCharsets.UTF_8));out.closeEntry();
        }
        Files.move(pending,output,StandardCopyOption.REPLACE_EXISTING);String hash=digest(output);Mix.publish(output.toFile(),hash);AutoHost.publish(hash);seen=identity;
    }catch(Exception e){getLogger().warning("FIXTURE merge error: "+e);}}
}
