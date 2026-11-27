package com.urlcustomdiscs.workshop;

import java.util.*;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

final class WorkshopItems {
    private final DiscWorkshop plugin;
    final NamespacedKey kind,song;
    WorkshopItems(DiscWorkshop plugin) {this.plugin=plugin;kind=new NamespacedKey(plugin,"kind");song=new NamespacedKey(plugin,"song");}
    String kind(ItemStack item) {return item!=null&&item.hasItemMeta()?item.getItemMeta().getPersistentDataContainer().get(kind,PersistentDataType.STRING):null;}
    boolean disc(ItemStack item) {return "disc".equals(kind(item));}
    boolean burner(ItemStack item) {return "burner".equals(kind(item));}
    String song(ItemStack item) {return disc(item)?item.getItemMeta().getPersistentDataContainer().get(song,PersistentDataType.STRING):null;}
    ItemStack blank() {ItemStack item=new ItemStack(Material.MUSIC_DISC_13);decorate(item,null);return item;}
    ItemStack burner() {
        ItemStack item=new ItemStack(Material.JUKEBOX);ItemMeta meta=item.getItemMeta();
        meta.getPersistentDataContainer().set(kind,PersistentDataType.STRING,"burner");
        meta.displayName(text("Disc Burner",NamedTextColor.AQUA));meta.setItemModel(NamespacedKey.fromString("discworkshop:disc_burner"));
        meta.lore(List.of(text("Place and right-click to open the music bench",NamedTextColor.GRAY)));
        item.setItemMeta(meta);return item;
    }
    ItemStack recorded(String id) {
        LibraryStore.Song value=plugin.store.song(id);if(value==null)throw new IllegalArgumentException("Song no longer exists");
        ItemStack item=blank();decorate(item,value);return item;
    }
    void decorate(ItemStack item,LibraryStore.Song value) {
        ItemMeta meta=item.getItemMeta();meta.getPersistentDataContainer().set(kind,PersistentDataType.STRING,"disc");
        meta.setMaxStackSize(1);
        if(value==null)meta.getPersistentDataContainer().remove(song);else meta.getPersistentDataContainer().set(song,PersistentDataType.STRING,value.id());
        meta.setItemModel(NamespacedKey.fromString(value==null?"discworkshop:empty_disc":"discworkshop:recorded_disc"));
        meta.displayName(text(value==null?"Empty Music Disc":value.title(),NamedTextColor.AQUA));
        List<Component> lore=new ArrayList<>();
        if(value!=null) {
            String owner=plugin.store.account(UUID.fromString(value.owner()),value.owner()).name();
            lore.add(text("By "+owner+" | "+(int)value.seconds()/60+":"+String.format(Locale.ROOT,"%02d",(int)value.seconds()%60),NamedTextColor.GRAY));
            lore.add(text("Play in a jukebox | Unburn at a disc burner",NamedTextColor.GRAY));
        } else lore.add(text("Choose any server song at a disc burner",NamedTextColor.GRAY));
        meta.lore(lore);item.setItemMeta(meta);
        item.unsetData(DataComponentTypes.JUKEBOX_PLAYABLE);
    }
    boolean normalize(ItemStack item) {
        String id=song(item);if(id!=null&&plugin.store.song(id)==null){decorate(item,null);return true;}return false;
    }
    void normalize(Inventory inventory) {
        for(int slot=0;slot<inventory.getSize();slot++) {
            ItemStack item=inventory.getItem(slot);if(item!=null&&normalize(item))inventory.setItem(slot,item);
        }
    }
    static Component text(String value,NamedTextColor color) {return Component.text(value,color).decoration(TextDecoration.ITALIC,false);}
    static ItemStack button(Material material,String name,String... lore) {
        ItemStack item=new ItemStack(material);ItemMeta meta=item.getItemMeta();meta.displayName(text(name,NamedTextColor.AQUA));
        meta.lore(Arrays.stream(lore).map(s->text(s,NamedTextColor.GRAY)).toList());item.setItemMeta(meta);return item;
    }
}
