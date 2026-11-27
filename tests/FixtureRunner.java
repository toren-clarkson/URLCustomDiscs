import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.plugin.java.JavaPlugin;
import com.urlcustomdiscs.workshop.WorkshopChecks;
public final class FixtureRunner extends JavaPlugin {
    WorkshopChecks checks;
    @Override public void onEnable(){checks=new WorkshopChecks();Bukkit.getScheduler().runTaskTimer(this,checks::pump,1,1);}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        try{checks.check(args[0]);getLogger().info("SWTEST PASS "+args[0]);}
        catch(Throwable e){getLogger().severe("SWTEST FAIL "+args[0]+": "+e);e.printStackTrace();}return true;
    }
}
