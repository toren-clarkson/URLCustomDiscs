package com.urlcustomdiscs.workshop;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.*;

/** The session owns one real disc, keeps it across tabs, and returns it exactly once on close. */
final class WorkshopMenu implements Listener {
    private final DiscWorkshop plugin;
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final NamespacedKey heldKey;
    static final class Session {
        final UUID owner;final Location bench;final BenchInput<ItemStack> input=new BenchInput<>();boolean switching;
        Session(UUID owner,Location bench){this.owner=owner;this.bench=bench;}
    }
    static final int[] CONTENT={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
    enum Tab { BURN,UNBURN,SONGS,SETTINGS,CONFIRM }
    static final class View implements InventoryHolder {
        final UUID owner;final Location bench;final Tab tab;final int page,inputSlot;final ItemStack expected;
        final String selected,action;final int songSlot;
        final Map<Integer,String> songs=new HashMap<>();final Map<Integer,Integer> slots=new HashMap<>();
        Inventory inventory;
        Session session;
        View(UUID owner,Location bench,Tab tab,int page,int inputSlot,ItemStack expected,String selected,String action,int songSlot) {
            this.owner=owner;this.bench=bench;this.tab=tab;this.page=page;this.inputSlot=inputSlot;
            this.expected=expected==null?null:expected.clone();this.selected=selected;this.action=action;this.songSlot=songSlot;
        }
        @Override public Inventory getInventory(){return inventory;}
    }
    WorkshopMenu(DiscWorkshop plugin) {this.plugin=plugin;heldKey=new NamespacedKey(plugin,"bench_held_disc");}
    void open(Player player,Location bench) {
        release(player);recover(player);
        Session session=new Session(player.getUniqueId(),bench);sessions.put(player.getUniqueId(),session);
        plugin.items.normalize(player.getInventory());int input=player.getInventory().getHeldItemSlot();
        ItemStack disc=player.getInventory().getItem(input);if(!plugin.items.disc(disc)){input=-1;disc=null;}
        if(disc!=null)insert(player,session,input);
        show(player,new View(player.getUniqueId(),bench,Tab.BURN,0,-1,session.input.peek(),null,null,-1));
        sound(player,Sound.BLOCK_CHEST_OPEN,.35f,1.3f);
    }
    private View change(View old,Tab tab,int page) {
        return new View(old.owner,old.bench,tab,page,-1,old.session.input.peek(),null,null,-1);
    }
    void show(Player player,View view) {
        if(!valid(player,view)){player.closeInventory();return;}
        Session session=sessions.get(player.getUniqueId());view.session=session;
        Inventory menu=Bukkit.createInventory(view,54,Component.text("Disc Burner | "+switch(view.tab){case BURN->"Burn";case UNBURN->"Unburn";case SONGS->"My songs";case SETTINGS->"Settings";case CONFIRM->"Confirm";}));
        view.inventory=menu;
        ItemStack filler=WorkshopItems.button(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<54;i++)menu.setItem(i,filler);
        menu.setItem(0,WorkshopItems.button(Material.MUSIC_DISC_13,"Burn a disc","Choose a song from the whole server"));
        menu.setItem(2,WorkshopItems.button(Material.GRINDSTONE,"Unburn a disc","Return one recorded disc to empty"));
        menu.setItem(4,WorkshopItems.button(Material.WRITABLE_BOOK,"My song slots","Create, edit, or delete your songs"));
        menu.setItem(6,WorkshopItems.button(Material.COMPARATOR,"Settings","Resource pack update preferences"));
        menu.setItem(8,WorkshopItems.button(Material.BARRIER,"Close"));
        for(int index:CONTENT)menu.setItem(index,null);
        menu.setItem(49,session.input.peek()==null?WorkshopItems.button(Material.HOPPER,"Insert a disc","Click a custom disc in your inventory below","Closing returns the disc to your inventory"):session.input.peek());
        if(view.tab==Tab.BURN) {
            List<LibraryStore.Song> songs=plugin.store.songs().values().stream().sorted(Comparator.comparing(LibraryStore.Song::title).thenComparing(LibraryStore.Song::id)).toList();
            int page=Math.min(view.page,Math.max(0,(songs.size()-1)/CONTENT.length));
            for(int i=0;i<CONTENT.length&&page*CONTENT.length+i<songs.size();i++) {
                var song=songs.get(page*CONTENT.length+i);int cell=CONTENT[i];view.songs.put(cell,song.id());
                ItemStack icon=plugin.items.recorded(song.id());var meta=icon.getItemMeta();var lore=new ArrayList<>(meta.lore());lore.add(WorkshopItems.text("Click to burn onto the selected empty disc",net.kyori.adventure.text.format.NamedTextColor.YELLOW));meta.lore(lore);icon.setItemMeta(meta);menu.setItem(cell,icon);
            }
            if(songs.isEmpty())menu.setItem(22,WorkshopItems.button(Material.PAPER,"No songs yet","Use My song slots to import the first song"));
            pagination(view,page,songs.size());
        } else if(view.tab==Tab.UNBURN) {
            menu.setItem(22,WorkshopItems.button(Material.GRINDSTONE,"Unburn selected disc","Select a recorded disc in your inventory","Then click here to confirm","The song and other copies stay available"));
        } else if(view.tab==Tab.SONGS) {
            var account=plugin.store.account(player.getUniqueId(),player.getName());int count=Math.max(plugin.settings.slots,account.slots().size());
            int page=Math.min(view.page,Math.max(0,(count-1)/CONTENT.length));
            for(int i=0;i<CONTENT.length&&page*CONTENT.length+i<count;i++) {
                int slot=page*CONTENT.length+i;String id=plugin.store.slot(player.getUniqueId(),slot);var song=plugin.store.song(id);int cell=CONTENT[i];view.slots.put(cell,slot);
                menu.setItem(cell,WorkshopItems.button(song==null?Material.PAPER:Material.MUSIC_DISC_13,
                    "Slot "+(slot+1)+": "+(song==null?"Empty":song.title()),
                    slot>=plugin.settings.slots?"Extra slot: deletion only (quota was reduced)":"Left-click: "+(song==null?"create song":"replace song"),
                    song==null?"Paste a YouTube or direct audio URL":"Right-click: delete song",
                    song==null?"Available to everyone after importing":"Replacing/deleting empties ALL previous copies"));
            }
            pagination(view,page,count);long wait=plugin.store.waitMillis(player.getUniqueId(),System.currentTimeMillis());
            menu.setItem(47,WorkshopItems.button(Material.CLOCK,"Song creation and editing",plugin.library.busy.contains(player.getUniqueId())?"Import running":"Cooldown: "+(wait/1000)+" seconds",plugin.settings.slots+" song slots per player"));
        } else if(view.tab==Tab.SETTINGS) {
            boolean auto=plugin.store.autoUpdate(player.getUniqueId());
            menu.setItem(20,WorkshopItems.button(auto?Material.LIME_DYE:Material.GRAY_DYE,"Automatic music updates: "+(auto?"ON":"OFF"),"Click to toggle music-triggered reloads","Joining and explicit updates still load packs","Other plugin updates can include new music"));
            menu.setItem(24,WorkshopItems.button(Material.KNOWLEDGE_BOOK,"Update now",plugin.delivery.status(player.getUniqueId()),"Download the latest combined server pack"));
            menu.setItem(31,WorkshopItems.button(Material.PAPER,"Music storage",plugin.store.songs().size()+" songs on the server","Unplayed songs expire after "+plugin.settings.expiration/3600000+" hours","A reload may interrupt current music"));
        } else {
            String description=switch(view.action){case "burn"->"Burn selected song onto this empty disc";case "unburn"->"Make this recorded disc empty";case "edit"->"Replace song: ALL previous copies become empty";case "delete"->"Delete song: ALL copies become empty";default->"Create song in this slot";};
            menu.setItem(22,WorkshopItems.button(Material.PAPER,description,"Click Confirm to continue"));
            menu.setItem(20,WorkshopItems.button(Material.LIME_CONCRETE,"Confirm"));menu.setItem(24,WorkshopItems.button(Material.RED_CONCRETE,"Cancel"));
        }
        session.switching=true;
        try {
            if(player.getOpenInventory().getTopInventory().getHolder() instanceof View previous&&previous.session==session)previous.inventory.setItem(49,null);
            player.openInventory(menu);
        } finally {session.switching=false;}
        if(player.getOpenInventory().getTopInventory().getHolder()!=view)release(player);
    }
    private void pagination(View v,int page,int count) {
        if(page>0)v.inventory.setItem(45,WorkshopItems.button(Material.ARROW,"Previous page"));
        if((page+1)*CONTENT.length<count)v.inventory.setItem(53,WorkshopItems.button(Material.ARROW,"Next page"));
    }
    private boolean valid(Player p,View v) {
        Session session=sessions.get(p.getUniqueId());if(session==null||session.input.closed()||(v.session!=null&&v.session!=session))return false;
        if(!v.owner.equals(p.getUniqueId())||!p.hasPermission("customdisc.use"))return false;
        if(v.bench==null||!p.getWorld().equals(v.bench.getWorld())||p.getLocation().distanceSquared(v.bench.clone().add(.5,.5,.5))>64||!plugin.burner(v.bench.getBlock())) {
            DiscWorkshop.tell(p,"Stay close to the disc burner to use it.");return false;
        }return true;
    }
    private View confirm(View v,String action,String song,int songSlot) {
        return new View(v.owner,v.bench,Tab.CONFIRM,v.page,-1,v.session.input.peek(),song,action,songSlot);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof View v))return;
        e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player p))return;
        if(e.getClick()!=ClickType.LEFT&&e.getClick()!=ClickType.RIGHT)return;
        int cell=e.getRawSlot(),inventorySlot=e.getSlot();ClickType type=e.getClick();
        boolean playerInventory=cell>=e.getView().getTopInventory().getSize()&&e.getClickedInventory()!=null;
        // Bukkit requires inventory opening/closing to happen outside the click transaction.
        plugin.onMain(()->{
            if(p.getOpenInventory().getTopInventory().getHolder()!=v)return;
            activate(p,v,cell,type,inventorySlot,playerInventory);
        });
    }
    void activate(Player p,View v,int cell,ClickType type,int inventorySlot,boolean playerInventory) {
        if(!valid(p,v)){p.closeInventory();return;}if(cell<0)return;
        if(cell>=54) {
            if(playerInventory&&(v.tab==Tab.BURN||v.tab==Tab.UNBURN)&&type==ClickType.LEFT) {
                ItemStack item=p.getInventory().getItem(inventorySlot);if(plugin.items.disc(item)) {
                    insert(p,v.session,inventorySlot);
                    show(p,new View(v.owner,v.bench,v.tab,v.page,-1,v.session.input.peek(),null,null,-1));
                    sound(p,Sound.ENTITY_ITEM_PICKUP,.35f,1.3f);
                } else {sound(p,Sound.BLOCK_NOTE_BLOCK_BASS,.3f,.6f);DiscWorkshop.tell(p,"Select a custom music disc from your inventory.");}
            }return;
        }
        try {
            if(cell!=49)sound(p,Sound.UI_BUTTON_CLICK,.35f,1.1f);
            if(cell==8){p.closeInventory();return;}
            if(cell==0||cell==2||cell==4||cell==6){show(p,change(v,switch(cell){case 0->Tab.BURN;case 2->Tab.UNBURN;case 4->Tab.SONGS;default->Tab.SETTINGS;},0));return;}
            if(cell==45&&v.page>0){show(p,change(v,v.tab,v.page-1));return;}
            if(cell==53){int size=v.tab==Tab.BURN?plugin.store.songs().size():plugin.store.account(v.owner,p.getName()).slots().size();if((v.page+1)*CONTENT.length<size)show(p,change(v,v.tab,v.page+1));return;}
            if(v.tab==Tab.BURN&&v.songs.containsKey(cell))show(p,confirm(v,"burn",v.songs.get(cell),-1));
            else if(v.tab==Tab.UNBURN&&cell==22)show(p,confirm(v,"unburn",null,-1));
            else if(v.tab==Tab.SONGS&&v.slots.containsKey(cell)) {
                int slot=v.slots.get(cell);String id=plugin.store.slot(v.owner,slot);
                if(type==ClickType.RIGHT&&!id.isEmpty())show(p,confirm(v,"delete",id,slot));
                else if(type!=ClickType.RIGHT&&slot<plugin.settings.slots)show(p,confirm(v,id.isEmpty()?"create":"edit",id,slot));
            } else if(v.tab==Tab.SETTINGS&&cell==20) {plugin.store.toggle(v.owner,p.getName());show(p,change(v,Tab.SETTINGS,0));}
            else if(v.tab==Tab.SETTINGS&&cell==24){plugin.delivery.manual(p);sound(p,Sound.BLOCK_NOTE_BLOCK_CHIME,.35f,1.25f);}
            else if(v.tab==Tab.CONFIRM&&cell==24)show(p,change(v,Tab.BURN,0));
            else if(v.tab==Tab.CONFIRM&&cell==20)perform(p,v);
            else if(cell==49) {
                ItemStack returned=v.session.input.take();persist(p,v.session);returnItem(p,returned);p.saveData();
                sound(p,Sound.ENTITY_ITEM_PICKUP,.35f,1f);show(p,change(v,v.tab==Tab.CONFIRM?Tab.BURN:v.tab,v.page));
            }
        } catch(Exception ex) {sound(p,Sound.BLOCK_NOTE_BLOCK_BASS,.35f,.6f);DiscWorkshop.tell(p,Objects.toString(ex.getMessage(),"The action could not finish. Try again."));}
    }
    private void perform(Player p,View v) throws Exception {
        if(v.action.equals("create")||v.action.equals("edit")) {
            plugin.store.checkImport(v.owner,v.songSlot,System.currentTimeMillis());
            if(plugin.library.busy.contains(v.owner))throw new IllegalStateException("Your previous import is still running.");
            if(!Objects.equals(v.selected,plugin.store.slot(v.owner,v.songSlot)))throw new IllegalStateException("This slot changed. Reopen My songs.");
            p.closeInventory();plugin.prompt(p,v.songSlot,v.selected);return;
        }
        if(v.action.equals("delete")) {
            plugin.library.delete(v.owner,v.selected,false);plugin.playback.invalidate();
            DiscWorkshop.tell(p,"Song deleted. Its discs are empty; no resource pack reload was triggered.");show(p,change(v,Tab.SONGS,0));return;
        }
        if(v.expected==null)throw new IllegalStateException("Insert a disc from your inventory first.");
        ItemStack item=v.session.input.peek();
        if(item==null||item.getAmount()!=1||!item.isSimilar(v.expected)||!plugin.items.disc(item))throw new IllegalStateException("The selected disc changed. Select it again.");
        plugin.items.normalize(item);
        if(v.action.equals("burn")) {
            if(plugin.items.song(item)!=null)throw new IllegalStateException("Unburn this disc before choosing another song.");
            if(plugin.store.song(v.selected)==null)throw new IllegalStateException("This song is no longer available.");
            v.session.input.replace(plugin.items.recorded(v.selected));DiscWorkshop.tell(p,"Disc burned. Play it in a jukebox.");
            sound(p,Sound.BLOCK_NOTE_BLOCK_CHIME,.5f,1.5f);
        } else {
            if(plugin.items.song(item)==null)throw new IllegalStateException("This disc is already empty.");
            v.session.input.replace(plugin.items.blank());DiscWorkshop.tell(p,"Disc unburned. The song and other discs stay available.");
            sound(p,Sound.BLOCK_GRINDSTONE_USE,.3f,1.25f);
        }
        persist(p,v.session);show(p,new View(v.owner,v.bench,Tab.BURN,0,-1,v.session.input.peek(),null,null,-1));
    }
    private void insert(Player p,Session session,int slot) {
        ItemStack item=p.getInventory().getItem(slot);if(!plugin.items.disc(item))throw new IllegalStateException("Choose a custom disc.");
        ItemStack incoming=item.clone();incoming.setAmount(1);plugin.items.normalize(incoming);
        ItemStack rest=item.clone();rest.setAmount(item.getAmount()-1);p.getInventory().setItem(slot,rest.getAmount()==0?null:rest);
        ItemStack previous=session.input.replace(incoming);returnItem(p,previous);persist(p,session);
    }
    private void persist(Player p,Session session) {
        ItemStack item=session.input.peek();
        if(item==null)p.getPersistentDataContainer().remove(heldKey);else p.getPersistentDataContainer().set(heldKey,PersistentDataType.BYTE_ARRAY,item.serializeAsBytes());
        p.saveData();
    }
    private void returnItem(Player p,ItemStack item) {
        if(item==null)return;plugin.items.normalize(item);
        for(ItemStack left:p.getInventory().addItem(item).values()) {
            var dropped=p.getWorld().dropItemNaturally(p.getLocation(),left);dropped.setOwner(p.getUniqueId());
            DiscWorkshop.tell(p,"Your inventory is full; your disc is at your feet.");
        }
    }
    void recover(Player p) {
        if(sessions.containsKey(p.getUniqueId()))return;
        byte[] bytes=p.getPersistentDataContainer().get(heldKey,PersistentDataType.BYTE_ARRAY);if(bytes==null)return;
        ItemStack item=ItemStack.deserializeBytes(bytes);returnItem(p,item);p.getPersistentDataContainer().remove(heldKey);p.saveData();
    }
    void normalize(Player p) {
        Session s=sessions.get(p.getUniqueId());if(s==null||s.input.peek()==null)return;
        if(plugin.items.normalize(s.input.peek())) {
            persist(p,s);
            if(p.getOpenInventory().getTopInventory().getHolder() instanceof View view&&view.session==s)view.inventory.setItem(49,s.input.peek());
        }
    }
    void release(Player p) {Session s=sessions.get(p.getUniqueId());if(s!=null)release(p,s);}
    private void release(Player p,Session s) {
        if(s.input.closed())return;
        ItemStack item=s.input.close();sessions.remove(p.getUniqueId(),s);
        if(p.getOpenInventory().getTopInventory().getHolder() instanceof View view&&view.session==s)view.inventory.setItem(49,null);
        p.getPersistentDataContainer().remove(heldKey);returnItem(p,item);p.saveData();
    }
    @EventHandler public void close(InventoryCloseEvent e) {
        if(e.getInventory().getHolder() instanceof View view&&view.session!=null&&!view.session.switching&&e.getPlayer() instanceof Player p) {
            e.getInventory().setItem(49,null);release(p,view.session);sound(p,Sound.BLOCK_CHEST_CLOSE,.25f,1.3f);
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void death(PlayerDeathEvent e) {
        Player p=e.getEntity();Session s=sessions.remove(p.getUniqueId());if(s==null)return;
        ItemStack item=s.input.close();p.getPersistentDataContainer().remove(heldKey);
        if(p.getOpenInventory().getTopInventory().getHolder() instanceof View view)view.inventory.setItem(49,null);
        if(item!=null){plugin.items.normalize(item);if(e.getKeepInventory())returnItem(p,item);else e.getDrops().add(item);}
    }
    private void sound(Player player,Sound sound,float volume,float pitch){player.playSound(player.getLocation(),sound,SoundCategory.MASTER,volume,pitch);}
    @EventHandler public void drag(InventoryDragEvent e) {if(e.getView().getTopInventory().getHolder() instanceof View)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void creative(InventoryCreativeEvent e) {if(e.getView().getTopInventory().getHolder() instanceof View)e.setCancelled(true);}
}
