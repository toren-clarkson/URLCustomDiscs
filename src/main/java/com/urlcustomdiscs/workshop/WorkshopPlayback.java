package com.urlcustomdiscs.workshop;

import java.io.IOException;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

final class WorkshopPlayback {
    private final DiscWorkshop plugin;
    final Map<Location,Active> playing=new HashMap<>();
    static final class Active {
        final Location location;final String song;final int channel;final long ends;
        final Set<UUID> listeners=new HashSet<>();boolean counted;
        Active(Location l,String song,int channel,long ends) {this.location=l;this.song=song;this.channel=channel;this.ends=ends;}
        String sound() {return PackFiles.soundKey(song,channel);}
    }
    WorkshopPlayback(DiscWorkshop plugin) {this.plugin=plugin;}
    int freeChannel() {
        for(int i=0;i<plugin.settings.channels;i++){int channel=i;if(playing.values().stream().noneMatch(a->a.channel==channel))return i;}return -1;
    }
    void start(Location location,String song,int channel) {
        LibraryStore.Song value=plugin.store.song(song);if(value==null)return;
        Active active=new Active(location.toBlockLocation(),song,channel,System.currentTimeMillis()+(long)(value.seconds()*1000));
        playing.put(active.location,active);listeners(active);
    }
    void stop(Location location) {
        Active active=playing.remove(location.toBlockLocation());if(active==null)return;
        for(UUID id:active.listeners){Player p=Bukkit.getPlayer(id);if(p!=null)p.stopSound(active.sound(),SoundCategory.RECORDS);}
    }
    void allStop() {for(Location l:List.copyOf(playing.keySet()))stop(l);}
    void invalidate() {
        for(Active a:List.copyOf(playing.values()))if(plugin.store.song(a.song)==null) {
            stop(a.location);
            if(a.location.getWorld().isChunkLoaded(a.location.getBlockX()>>4,a.location.getBlockZ()>>4)&&a.location.getBlock().getState() instanceof Jukebox box) {
                ItemStack record=box.getRecord();if(plugin.items.normalize(record)){box.setRecord(record);box.update();box.stopPlaying();}
            }
        }
        for(Player p:Bukkit.getOnlinePlayers())plugin.items.normalize(p.getInventory());
    }
    void tick() {
        long now=System.currentTimeMillis();
        for(Active a:List.copyOf(playing.values())) {
            if(now>=a.ends||plugin.store.song(a.song)==null||!a.location.getWorld().isChunkLoaded(a.location.getBlockX()>>4,a.location.getBlockZ()>>4)
                ||!(a.location.getBlock().getState() instanceof Jukebox box)||!a.song.equals(plugin.items.song(box.getRecord()))) {stop(a.location);continue;}
            listeners(a);
        }
    }
    private void listeners(Active active) {
        LibraryStore.Song song=plugin.store.song(active.song);if(song==null)return;
        boolean heard=false;
        for(Player player:active.location.getWorld().getPlayers()) {
            if(player.getLocation().distanceSquared(active.location.clone().add(.5,.5,.5))>plugin.settings.radius*(double)plugin.settings.radius)continue;
            if(plugin.delivery.has(player.getUniqueId(),active.song)) {
                if(active.listeners.add(player.getUniqueId()))player.playSound(active.location.clone().add(.5,.5,.5),active.sound(),SoundCategory.RECORDS,1,1);
                heard=true;
            } else {
                try {
                    if(plugin.store.notifyMissing(player.getUniqueId(),player.getName(),active.song))player.sendMessage(
                        Component.text("This jukebox is playing "+song.title()+". ",NamedTextColor.GRAY)
                            .append(Component.text("[Update music pack]",NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/customdisc pack"))));
                } catch(IOException e){plugin.getLogger().warning("Could not persist music notification: "+e.getMessage());}
            }
        }
        long now=System.currentTimeMillis();
        if(heard&&(!active.counted||now-song.lastPlayed()>=60000))try{plugin.store.played(active.song,now);active.counted=true;}catch(IOException e){plugin.getLogger().warning("Could not save song playback time: "+e.getMessage());}
    }
    void forget(UUID player) {for(Active active:playing.values())active.listeners.remove(player);}
}
