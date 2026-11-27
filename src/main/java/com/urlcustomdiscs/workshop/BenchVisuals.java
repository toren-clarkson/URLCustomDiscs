package com.urlcustomdiscs.workshop;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.world.*;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerQuitEvent;
import io.papermc.paper.event.block.BlockBreakProgressUpdateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Matrix4f;

/** Namespaced display overlay: custom placed-bench appearance without replacing vanilla block models. */
final class BenchVisuals implements Listener {
    private final DiscWorkshop plugin;
    private final NamespacedKey marker,position;
    final NamespacedKey yaw;
    private final Set<String> queued=new HashSet<>();
    private final Map<UUID,ItemDisplay> tracked=new HashMap<>();
    private final Map<Block,ItemDisplay> cracks=new HashMap<>();
    private final Map<Block,Map<UUID,Float>> miners=new HashMap<>();
    static float facingYaw(float playerYaw){return Math.floorMod(Math.round(playerYaw/90f)*90+180,360);}
    BenchVisuals(DiscWorkshop plugin){this.plugin=plugin;marker=new NamespacedKey(plugin,"bench_display");position=new NamespacedKey(plugin,"bench_position");yaw=new NamespacedKey(plugin,"bench_yaw");}
    void refreshLoaded(){for(World world:Bukkit.getWorlds())for(Chunk chunk:world.getLoadedChunks())refresh(chunk);}
    private String key(Chunk chunk){return chunk.getWorld().getUID()+":"+chunk.getX()+":"+chunk.getZ();}
    private void queue(Chunk chunk){String key=key(chunk);if(!queued.add(key))return;plugin.onMain(()->{queued.remove(key);if(chunk.isLoaded())refresh(chunk);});}
    @EventHandler public void loaded(ChunkLoadEvent e){queue(e.getChunk());}
    @EventHandler public void entitiesLoaded(EntitiesLoadEvent e){queue(e.getChunk());}
    void refresh(Chunk chunk) {
        if(!chunk.isLoaded())return;
        Map<String,ItemDisplay> existing=new HashMap<>();
        for(Entity entity:chunk.getEntities())if(entity instanceof ItemDisplay display&&display.getPersistentDataContainer().has(marker,PersistentDataType.BYTE)) {
            int[] pos=display.getPersistentDataContainer().get(position,PersistentDataType.INTEGER_ARRAY);
            if(pos==null||pos.length!=3||(pos[0]>>4)!=chunk.getX()||(pos[2]>>4)!=chunk.getZ()||!plugin.burner(chunk.getWorld().getBlockAt(pos[0],pos[1],pos[2]))) {display.remove();continue;}
            String key=pos[0]+":"+pos[1]+":"+pos[2];
            if(existing.putIfAbsent(key,display)!=null){display.remove();continue;}tracked.put(display.getUniqueId(),display);
        }
        for(BlockState state:chunk.getTileEntities(false))if(state instanceof Jukebox box&&plugin.burner(box.getBlock())) {
            String key=box.getX()+":"+box.getY()+":"+box.getZ();
            ItemDisplay display=existing.get(key);
            if(display==null) {
                Location center=box.getLocation().add(.5,.5,.5);center.setYaw(box.getPersistentDataContainer().getOrDefault(yaw,PersistentDataType.FLOAT,0f));
                display=box.getWorld().spawn(center,ItemDisplay.class,d->{
                    d.getPersistentDataContainer().set(marker,PersistentDataType.BYTE,(byte)1);
                    d.getPersistentDataContainer().set(position,PersistentDataType.INTEGER_ARRAY,new int[]{box.getX(),box.getY(),box.getZ()});
                    d.setPersistent(true);d.setInvulnerable(true);d.setGravity(false);d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    d.setTransformationMatrix(new Matrix4f().scaling(1.003f));d.setDisplayWidth(1.1f);d.setDisplayHeight(1.1f);d.setViewRange(1f);
                });
            }
            // The block at the display origin is opaque; sampling its light makes the model black.
            display.setBrightness(new Display.Brightness(15,15));display.setShadowStrength(0);
            display.setRotation(box.getPersistentDataContainer().getOrDefault(yaw,PersistentDataType.FLOAT,0f),0);
            display.setItemStack(plugin.items.burner());tracked.put(display.getUniqueId(),display);
        }
    }
    void remove(Block block) {
        clearCracks(block);
        for(Entity entity:block.getWorld().getNearbyEntities(block.getLocation().add(.5,.5,.5),.6,.6,.6))if(entity instanceof ItemDisplay display&&display.getPersistentDataContainer().has(marker,PersistentDataType.BYTE)) {
            int[] p=display.getPersistentDataContainer().get(position,PersistentDataType.INTEGER_ARRAY);
            if(p!=null&&p.length==3&&p[0]==block.getX()&&p[1]==block.getY()&&p[2]==block.getZ()){tracked.remove(display.getUniqueId());display.remove();}
        }
    }
    @EventHandler(priority=EventPriority.MONITOR) public void progress(BlockBreakProgressUpdateEvent e){
        Block block=e.getBlock();if(!plugin.burner(block))return;
        if(e.getProgress()<=0){forget(block,e.getEntity().getUniqueId());return;}
        miners.computeIfAbsent(block,k->new HashMap<>()).put(e.getEntity().getUniqueId(),e.getProgress());renderCracks(block);
    }
    @EventHandler(priority=EventPriority.MONITOR) public void abort(BlockDamageAbortEvent e){forget(e.getBlock(),e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void broken(BlockBreakEvent e){clearCracks(e.getBlock());}
    @EventHandler public void quit(PlayerQuitEvent e){for(Block block:List.copyOf(miners.keySet()))forget(block,e.getPlayer().getUniqueId());}
    private void forget(Block block,UUID miner){var active=miners.get(block);if(active==null)return;active.remove(miner);if(active.isEmpty())clearCracks(block);else renderCracks(block);}
    private void renderCracks(Block block){
        float progress=Collections.max(miners.get(block).values());int stage=Math.min(9,Math.max(0,(int)(progress*10)));
        ItemDisplay display=cracks.computeIfAbsent(block,b->b.getWorld().spawn(b.getLocation().add(.5,.5,.5),ItemDisplay.class,d->{
            d.setPersistent(false);d.setInvulnerable(true);d.setGravity(false);d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setTransformationMatrix(new Matrix4f().scaling(1.008f));d.setBrightness(new Display.Brightness(15,15));d.setShadowStrength(0);
            d.setDisplayWidth(1.1f);d.setDisplayHeight(1.1f);
        }));
        ItemStack item=new ItemStack(Material.PAPER);var meta=item.getItemMeta();
        // Item models live in the discworkshop asset namespace, independently of plugin PDC keys.
        meta.setItemModel(new NamespacedKey("discworkshop","bench_cracks_"+stage));item.setItemMeta(meta);display.setItemStack(item);
    }
    private void clearCracks(Block block){miners.remove(block);ItemDisplay display=cracks.remove(block);if(display!=null)display.remove();}
    void close(){for(Block block:List.copyOf(cracks.keySet()))clearCracks(block);}
    void tick() {
        for(Block block:List.copyOf(miners.keySet())){
            if(!block.getWorld().isChunkLoaded(block.getX()>>4,block.getZ()>>4)){clearCracks(block);continue;}
            for(UUID id:List.copyOf(miners.get(block).keySet())){Player p=Bukkit.getPlayer(id);if(p==null||!p.getWorld().equals(block.getWorld())||!block.equals(p.getTargetBlockExact(6)))forget(block,id);}
        }
        for(ItemDisplay display:List.copyOf(tracked.values())) {
            if(!display.isValid()){tracked.remove(display.getUniqueId());continue;}
            int[] p=display.getPersistentDataContainer().get(position,PersistentDataType.INTEGER_ARRAY);
            if(p==null||p.length!=3){tracked.remove(display.getUniqueId());display.remove();continue;}
            if(!display.getWorld().isChunkLoaded(p[0]>>4,p[2]>>4)){tracked.remove(display.getUniqueId());continue;}
            if(!plugin.burner(display.getWorld().getBlockAt(p[0],p[1],p[2]))){tracked.remove(display.getUniqueId());display.remove();}
        }
    }
}
