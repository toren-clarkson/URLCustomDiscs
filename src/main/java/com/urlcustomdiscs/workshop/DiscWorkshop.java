package com.urlcustomdiscs.workshop;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class DiscWorkshop extends JavaPlugin implements Listener {
    WorkshopConfig settings;
    LibraryStore store;
    RspmBridge bridge;
    DeliveryGate delivery;
    WorkshopLibrary library;
    WorkshopItems items;
    WorkshopMenu menus;
    WorkshopPlayback playback;
    BenchVisuals visuals;
    final Map<UUID,Prompt> prompts=new ConcurrentHashMap<>();
    private final Map<UUID,Integer> interactions=new HashMap<>();
    private final JukeboxUseGuard<String> jukeboxGuard=new JukeboxUseGuard<>();
    private int ticks;
    volatile boolean debugImports;
    record Prompt(int slot,String expected,long expires) {}
    @Override public void onEnable() {
        try {
            if(!Bukkit.getMinecraftVersion().equals("26.3"))throw new IllegalStateException("This workshop build targets Paper 26.3.");
            saveDefaultConfig();
            if(getConfig().getInt("config-version",0)<3) {
                Path config=getDataFolder().toPath().resolve("config.yml");
                Files.copy(config,config.resolveSibling("upstream-config-backup.yml"),StandardCopyOption.REPLACE_EXISTING);
                Files.delete(config);saveDefaultConfig();reloadConfig();
                getLogger().warning("Backed up the upstream configuration. Existing upstream API songs are not migrated automatically.");
            }
            settings=new WorkshopConfig(getConfig());debugImports=getConfig().getBoolean("youtube.debug",false);store=new LibraryStore(getDataFolder().toPath(),settings);
            bridge=new RspmBridge(this);delivery=new DeliveryGate(this,bridge);
            library=new WorkshopLibrary(this);items=new WorkshopItems(this);menus=new WorkshopMenu(this);playback=new WorkshopPlayback(this);
            visuals=new BenchVisuals(this);
            getServer().getPluginManager().registerEvents(this,this);getServer().getPluginManager().registerEvents(menus,this);
            getServer().getPluginManager().registerEvents(visuals,this);visuals.refreshLoaded();
            library.expire(System.currentTimeMillis());bridge.register(library.export);
            for(Player player:Bukkit.getOnlinePlayers()){menus.recover(player);attach(player);}
            Bukkit.getScheduler().runTaskTimer(this,this::tick,10,10);
            getLogger().info("Disc Workshop ready: Paper 26.3, "+settings.slots+" slots/player. ResourcePackManager owns merging, hosting, and delivery.");
        } catch(Exception e) {
            getLogger().log(Level.SEVERE,"Disc Workshop could not start. Check ResourcePackManager compatibility and the saved data.",e);
            getServer().getPluginManager().disablePlugin(this);
        }
    }
    @Override public void onDisable() {
        for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof WorkshopMenu.View)p.closeInventory();
        if(playback!=null)playback.allStop();if(visuals!=null)visuals.close();
        if(library!=null)library.close();if(delivery!=null)delivery.close();prompts.clear();
    }
    static void tell(Player player,String text) {player.sendMessage(Component.text("♪ ",NamedTextColor.AQUA).append(Component.text(text,NamedTextColor.GRAY)));}
    boolean burner(Block block) {
        return block!=null&&block.getState() instanceof Jukebox box&&"burner".equals(box.getPersistentDataContainer().get(items.kind,PersistentDataType.STRING));
    }
    private void attach(Player p) {
        try{delivery.attach(p);}catch(Exception e){delivery.error="Cannot attach Paper 26.3 pack filter: "+e.getMessage();getLogger().log(Level.SEVERE,delivery.error,e);}
    }
    @EventHandler public void joined(PlayerJoinEvent e) {
        menus.recover(e.getPlayer());
        attach(e.getPlayer());Bukkit.getScheduler().runTaskLater(this,()->{
            Player p=e.getPlayer();if(!p.isOnline())return;items.normalize(p.getInventory());
            try{for(String notice:store.takeNotices(p.getUniqueId(),p.getName()))tell(p,notice);}catch(Exception ex){getLogger().warning(ex.getMessage());}
        },25);
    }
    @EventHandler public void quit(PlayerQuitEvent e) {
        menus.release(e.getPlayer());
        UUID id=e.getPlayer().getUniqueId();prompts.remove(id);delivery.forget(id);playback.forget(id);interactions.remove(id);
    }
    @EventHandler public void status(PlayerResourcePackStatusEvent e) {delivery.status(e);}
    @EventHandler public void pluginEnabled(PluginEnableEvent e) {
        if(e.getPlugin().getName().equals("ResourcePackManager"))Bukkit.getScheduler().runTask(this,()->{
            try{bridge.register(library.export);}catch(Exception ex){getLogger().log(Level.SEVERE,"Could not re-register the music pack",ex);}
        });
    }
    void prompt(Player player,int slot,String expected) {
        prompts.put(player.getUniqueId(),new Prompt(slot,expected,System.currentTimeMillis()+120000));
        tell(player,"Paste a YouTube video link or a direct audio URL into chat. Your message stays private. Type cancel to stop.");
    }
    @EventHandler(priority=EventPriority.LOWEST) public void chat(AsyncChatEvent e) {
        Prompt prompt=prompts.remove(e.getPlayer().getUniqueId());if(prompt==null)return;
        e.setCancelled(true);String text=PlainTextComponentSerializer.plainText().serialize(e.message()).strip();
        Bukkit.getScheduler().runTask(this,()->{
            Player p=e.getPlayer();if(!p.isOnline())return;
            if(text.equalsIgnoreCase("cancel")){tell(p,"Song entry cancelled.");return;}
            if(System.currentTimeMillis()>prompt.expires()){tell(p,"Song entry expired. Open My songs to try again.");return;}
            try {
                if(!p.hasPermission("customdisc.use"))throw new IllegalStateException("You do not have permission to import songs.");
                if(!Objects.equals(prompt.expected(),store.slot(p.getUniqueId(),prompt.slot())))throw new IllegalStateException("Your song slot changed. Reopen the bench.");
                AudioSource.Source source=AudioSource.parse(text);
                library.request(p.getUniqueId(),p.getName(),prompt.slot(),source,message->onMain(()->{if(p.isOnline())tell(p,message);}))
                    .whenComplete((song,error)->onMain(()->{
                        if(error!=null) {Throwable cause=error.getCause()==null?error:error.getCause();if(p.isOnline())tell(p,"Import failed: "+cause.getMessage()+" Your previous song was kept.");}
                        else {playback.invalidate();if(p.isOnline())tell(p,"Saved "+song.title()+" in slot "+(song.slot()+1)+". Burn empty discs at a disc burner.");}
                    }));
                tell(p,"Song import queued. You can keep playing while it finishes.");
            } catch(IllegalArgumentException invalid) {prompts.put(p.getUniqueId(),prompt);tell(p,invalid.getMessage());}
            catch(Exception ex){tell(p,Objects.toString(ex.getMessage(),"Could not start the import."));}
        });
    }
    void onMain(Runnable task) {if(isEnabled())Bukkit.getScheduler().runTask(this,task);}
    @EventHandler(priority=EventPriority.HIGHEST) public void interact(PlayerInteractEvent e) {
        if(e.getAction()!=Action.RIGHT_CLICK_BLOCK||e.getHand()==null||e.useInteractedBlock()==Event.Result.DENY)return;
        Block block=e.getClickedBlock();if(block==null||block.getType()!=Material.JUKEBOX)return;
        Player p=e.getPlayer();ItemStack held=e.getItem();Jukebox box=(Jukebox)block.getState();
        boolean workshopBox=burner(block)||items.disc(box.getRecord())||items.disc(held);
        if(workshopBox&&e.getHand()==EquipmentSlot.OFF_HAND) {
            e.setCancelled(true);jukeboxDebug("IGNORE_OFF_HAND",e,block);return;
        }
        if(burner(block)) {
            e.setCancelled(true);if(duplicate(p)||!p.hasPermission("customdisc.use"))return;
            visuals.refresh(block.getChunk());
            menus.open(p,block.getLocation());return;
        }
        if(items.disc(box.getRecord())) {
            e.setCancelled(true);if(duplicate(p))return;
            if(!jukeboxGuard.canEject(useKey(p,block),System.currentTimeMillis())){jukeboxDebug("IGNORE_INSERT_FOLLOWUP",e,block);return;}
            jukeboxDebug("EJECT",e,block);
            playback.stop(block.getLocation());ItemStack record=box.getRecord();
            if(items.normalize(record)){box.setRecord(record);box.update();box.stopPlaying();}
            box.eject();return;
        }
        if(!items.disc(held))return;
        e.setCancelled(true);if(duplicate(p)||!p.hasPermission("customdisc.use"))return;
        if(box.hasRecord()){tell(p,"Eject the current disc first.");return;}
        if(items.normalize(held))setHand(p,e.getHand(),held);
        String song=items.song(held);if(song==null){tell(p,"This disc is empty. Burn a song at a disc burner first.");return;}
        int channel=playback.freeChannel();if(channel<0){tell(p,"All custom jukebox channels are busy. Stop another jukebox first.");return;}
        ItemStack record=held.clone();record.setAmount(1);box.setRecord(record);box.update();box.stopPlaying();
        jukeboxGuard.inserted(useKey(p,block),System.currentTimeMillis());jukeboxDebug("INSERT",e,block);
        if(p.getGameMode()!=GameMode.CREATIVE){held.setAmount(held.getAmount()-1);setHand(p,e.getHand(),held);}
        playback.start(block.getLocation(),song,channel);tell(p,"Now playing: "+store.song(song).title());
    }
    private void setHand(Player p,EquipmentSlot hand,ItemStack item){if(hand==EquipmentSlot.HAND)p.getInventory().setItemInMainHand(item);else p.getInventory().setItemInOffHand(item);}
    private String useKey(Player p,Block block){return p.getUniqueId()+":"+block.getWorld().getUID()+":"+block.getX()+":"+block.getY()+":"+block.getZ();}
    private void jukeboxDebug(String action,PlayerInteractEvent event,Block block){if(debugImports)getLogger().info("Jukebox debug: action="+action+"; hand="+event.getHand()+"; tick="+Bukkit.getCurrentTick()+"; block="+block.getX()+","+block.getY()+","+block.getZ());}
    private boolean duplicate(Player p) {Integer tick=interactions.put(p.getUniqueId(),Bukkit.getCurrentTick());return tick!=null&&tick==Bukkit.getCurrentTick();}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void place(BlockPlaceEvent e) {
        if(items.burner(e.getItemInHand())&&e.getBlockPlaced().getState() instanceof Jukebox box) {
            box.getPersistentDataContainer().set(items.kind,PersistentDataType.STRING,"burner");box.update();
            box.getPersistentDataContainer().set(visuals.yaw,PersistentDataType.FLOAT,BenchVisuals.facingYaw(e.getPlayer().getLocation().getYaw()));box.update();
            onMain(()->visuals.refresh(e.getBlockPlaced().getChunk()));
        }
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void drops(BlockDropItemEvent e) {
        if(e.getBlockState() instanceof Jukebox box&&"burner".equals(box.getPersistentDataContainer().get(items.kind,PersistentDataType.STRING)))
            for(var entity:e.getItems())if(entity.getItemStack().getType()==Material.JUKEBOX){ItemStack burner=items.burner();burner.setAmount(entity.getItemStack().getAmount());entity.setItemStack(burner);}
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void broken(BlockBreakEvent e) {playback.stop(e.getBlock().getLocation());visuals.remove(e.getBlock());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void explode(BlockExplodeEvent e) {for(Block b:e.blockList()){playback.stop(b.getLocation());visuals.remove(b);}}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void explode(EntityExplodeEvent e) {for(Block b:e.blockList()){playback.stop(b.getLocation());visuals.remove(b);}}
    @EventHandler public void unload(ChunkUnloadEvent e) {
        for(Location l:List.copyOf(playback.playing.keySet()))if(l.getWorld().equals(e.getWorld())&&(l.getBlockX()>>4)==e.getChunk().getX()&&(l.getBlockZ()>>4)==e.getChunk().getZ())playback.stop(l);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void hopper(InventoryMoveItemEvent e) {
        ItemStack item=e.getItem();if(items.normalize(item))e.setItem(item);
        if(items.disc(item)&&e.getDestination().getHolder() instanceof Jukebox)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void opened(InventoryOpenEvent e) {
        if(!(e.getInventory().getHolder() instanceof WorkshopMenu.View))items.normalize(e.getInventory());
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void pickup(EntityPickupItemEvent e) {
        ItemStack item=e.getItem().getItemStack();if(items.normalize(item))e.getItem().setItemStack(item);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void craft(PrepareItemCraftEvent e) {
        for(ItemStack ingredient:e.getInventory().getMatrix())if(items.disc(ingredient)||items.burner(ingredient)){e.getInventory().setResult(null);return;}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void autoCraft(CrafterCraftEvent e) {
        if(e.getBlock().getState() instanceof org.bukkit.block.Crafter crafter)
            for(ItemStack ingredient:crafter.getInventory().getContents())if(items.disc(ingredient)||items.burner(ingredient)){e.setCancelled(true);return;}
    }
    private void tick() {
        jukeboxGuard.prune(System.currentTimeMillis());
        delivery.tick();playback.tick();ticks++;
        if(ticks%2==0)for(Player player:Bukkit.getOnlinePlayers()) {
            items.normalize(player.getInventory());menus.normalize(player);
            if(player.getOpenInventory().getTopInventory().getHolder() instanceof WorkshopMenu.View view) {
                if(!player.getWorld().equals(view.bench.getWorld())||player.getLocation().distanceSquared(view.bench.clone().add(.5,.5,.5))>64||!burner(view.bench.getBlock()))player.closeInventory();
            }
        }
        if(ticks%2==0)visuals.tick();
        if(ticks%120==0) {
            library.expire(System.currentTimeMillis());playback.invalidate();
            for(Player player:Bukkit.getOnlinePlayers())try{for(String notice:store.takeNotices(player.getUniqueId(),player.getName()))tell(player,notice);}catch(Exception e){getLogger().warning(e.getMessage());}
        }
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        String sub=args.length==0?"help":args[0].toLowerCase(Locale.ROOT);
        if(sub.equals("debug")&&sender.hasPermission("customdisc.admin")) {
            if(args.length>1) {
                if(!Set.of("on","off").contains(args[1].toLowerCase(Locale.ROOT))){sender.sendMessage("Usage: /customdisc debug [on|off]");return true;}
                debugImports=args[1].equalsIgnoreCase("on");getConfig().set("youtube.debug",debugImports);saveConfig();
            }
            sender.sendMessage("YouTube import debugging: "+(debugImports?"ON":"OFF")+". Failures always produce safe summaries; diagnostics/last-youtube-import.json contains the last YouTube attempt labels.");return true;
        }
        if(sub.equals("status")&&sender.hasPermission("customdisc.admin")) {
            sender.sendMessage("Disc Workshop: "+store.songs().size()+" songs; "+library.busy.size()+" imports; "+playback.playing.size()+" jukeboxes; RSPM ready="+bridge.ready()+"; datapack="+(Bukkit.getRecipe(NamespacedKey.fromString("discworkshop:empty_disc"))!=null)+"; delivery="+Objects.toString(delivery.error,"OK")+"; import="+Objects.toString(library.error,"OK"));return true;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("Use /customdisc status from the console.");return true;}
        if(sub.equals("cancel")){prompts.remove(p.getUniqueId());tell(p,"Private song entry cancelled.");return true;}
        if(!p.hasPermission("customdisc.use")){tell(p,"You do not have permission to use the disc workshop.");return true;}
        if(sub.equals("pack")) {try{delivery.manual(p);}catch(Exception e){tell(p,"Could not request the pack: "+e.getMessage());}return true;}
        if(sub.equals("give")&&p.hasPermission("customdisc.admin")) {
            ItemStack item=args.length>1&&args[1].equalsIgnoreCase("burner")?items.burner():items.blank();
            p.getInventory().addItem(item).values().forEach(left->p.getWorld().dropItemNaturally(p.getLocation(),left));return true;
        }
        tell(p,"Craft an empty disc and a disc burner. Place the burner and right-click it to burn, unburn, or manage songs. /customdisc pack updates your resources; /customdisc cancel ends private URL entry.");return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args) {
        if(args.length==2&&args[0].equalsIgnoreCase("debug")&&sender.hasPermission("customdisc.admin"))return List.of("on","off");
        if(args.length!=1)return List.of();return (sender.hasPermission("customdisc.admin")?List.of("help","cancel","pack","status","give","debug"):List.of("help","cancel","pack")).stream().filter(s->s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
