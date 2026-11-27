package com.urlcustomdiscs.workshop;

import io.netty.channel.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/** Paper 26.3 adapter: filters only RSPM's pack, never fabricates client acknowledgements. */
final class DeliveryGate implements AutoCloseable {
    static final String HANDLER="disc_workshop_delivery";
    private final PackGateway bridge;
    private final Predicate<UUID> automatic;
    private final BiConsumer<Player,String> feedback;
    private final long publicationTimeout,clientTimeout;
    private final ExecutorService metadata=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"DiscWorkshop-pack-metadata");t.setDaemon(true);return t;});
    private final Map<UUID,Session> sessions=new ConcurrentHashMap<>();
    private final Map<UUID,Channel> channels=new ConcurrentHashMap<>();
    volatile String error;
    volatile String warning;
    private volatile boolean closed;
    static final class Session {
        PackFiles.Snapshot loaded;
        Request inFlight;
        Pending queued;
        long manualUntil;
        boolean hasReceived;
    }
    record Request(PackFiles.Snapshot snapshot,long started) {}
    record Pending(UUID player,ChannelHandlerContext context,Object packet,PackFiles.Snapshot snapshot) {}
    DeliveryGate(DiscWorkshop plugin,RspmBridge bridge) {
        this(bridge,plugin.store::autoUpdate,plugin.settings.publicationTimeout,plugin.settings.clientTimeout,DiscWorkshop::tell);
    }
    DeliveryGate(PackGateway bridge,Predicate<UUID> automatic,long publicationTimeout,long clientTimeout,BiConsumer<Player,String> feedback) {
        this.bridge=bridge;this.automatic=automatic;this.publicationTimeout=publicationTimeout;this.clientTimeout=clientTimeout;this.feedback=feedback;
    }
    void attach(Player player) throws ReflectiveOperationException {
        Object handle=player.getClass().getMethod("getHandle").invoke(player);
        Object listener=handle.getClass().getField("connection").get(handle);
        Object connection=listener.getClass().getField("connection").get(listener);
        Channel channel=(Channel)connection.getClass().getField("channel").get(connection);
        if(channel==null)throw new ReflectiveOperationException("Player connection has no network channel.");
        UUID id=player.getUniqueId();sessions.computeIfAbsent(id,k->new Session());channels.put(id,channel);
        Runnable install=()->{
            if(closed||!channel.isOpen())return;
            if(channel.pipeline().get(HANDLER)!=null)channel.pipeline().remove(HANDLER);
            if(channel.pipeline().get("packet_handler")==null) {
                error="Paper packet_handler is unavailable; music imports are paused.";return;
            }
            channel.pipeline().addBefore("packet_handler",HANDLER,handler(id));
        };
        if(channel.eventLoop().inEventLoop())install.run();else channel.eventLoop().execute(install);
    }
    ChannelOutboundHandlerAdapter handler(UUID player) {
        sessions.computeIfAbsent(player,k->new Session());
        return new ChannelOutboundHandlerAdapter() {
            @Override public void write(ChannelHandlerContext ctx,Object packet,ChannelPromise promise) throws Exception {
                if(!packet.getClass().getName().endsWith(".ClientboundResourcePackPushPacket")) {ctx.write(packet,promise);return;}
                UUID pack=(UUID)packet.getClass().getMethod("id").invoke(packet);
                if(!RspmBridge.PACK_ID.equals(pack)) {ctx.write(packet,promise);return;}
                String hash=(String)packet.getClass().getMethod("hash").invoke(packet);
                // Complete the caller's write even when policy suppresses this request. No fake status event.
                PackFiles.Snapshot known=bridge.cached(hash);
                if(known!=null) {dispatch(new Pending(player,ctx,packet,known),promise);return;}
                try {
                    metadata.execute(()->{
                        PackFiles.Snapshot snapshot=null;
                        try{snapshot=bridge.snapshot(hash);}catch(Exception e){warning="Could not identify merged pack: "+e.getMessage();}
                        PackFiles.Snapshot result=snapshot;
                        ctx.executor().execute(()->dispatch(new Pending(player,ctx,packet,result),promise));
                    });
                } catch(RejectedExecutionException shuttingDown) {promise.trySuccess();}
            }
        };
    }
    private void dispatch(Pending pending,ChannelPromise promise) {
        if(closed||!pending.context().channel().isOpen()) {promise.trySuccess();return;}
        Session session=sessions.get(pending.player());if(session==null){promise.trySuccess();return;}
        synchronized(session) {
            PackFiles.Snapshot next=pending.snapshot();
            boolean manual=session.manualUntil>System.currentTimeMillis();
            boolean initial=!session.hasReceived;
            if(next!=null&&session.loaded!=null&&next.hash().equals(session.loaded.hash())&&!manual) {promise.trySuccess();return;}
            boolean musicOnly=next!=null&&session.loaded!=null&&next.otherFingerprint().equals(session.loaded.otherFingerprint());
            if(!initial&&!manual&&!automatic.test(pending.player())&&(musicOnly||next==null)) {promise.trySuccess();return;}
            if(session.inFlight!=null) {
                // The fixed RSPM UUID makes status events ambiguous for overlapping requests. Serialize them.
                session.queued=pending;promise.trySuccess();return;
            }
            session.manualUntil=0;session.hasReceived=true;
            session.inFlight=new Request(next,System.currentTimeMillis());
            pending.context().writeAndFlush(pending.packet(),promise);
        }
    }
    void manual(Player player) throws ReflectiveOperationException {
        Session session=sessions.computeIfAbsent(player.getUniqueId(),k->new Session());
        if(!bridge.ready()) {feedback.accept(player,"The server pack is still building. Try Update now again shortly.");return;}
        synchronized(session) {session.manualUntil=System.currentTimeMillis()+publicationTimeout;}
        bridge.send(player);
    }
    boolean has(UUID player,String song) {
        Session s=sessions.get(player);if(s==null)return false;
        synchronized(s){return s.loaded!=null&&s.loaded.songs().contains(song);}
    }
    String status(UUID player) {
        Session s=sessions.get(player);if(s==null)return "Waiting for the server resource pack";
        synchronized(s) {return s.inFlight!=null?"Loading resource pack":s.loaded==null?"Music pack not loaded":s.loaded.songs().size()+" songs loaded";}
    }
    void status(PlayerResourcePackStatusEvent event) {
        if(!RspmBridge.PACK_ID.equals(event.getID()))return;
        Session session=sessions.get(event.getPlayer().getUniqueId());if(session==null)return;
        String status=event.getStatus().name();
        if(!Set.of("SUCCESSFULLY_LOADED","DECLINED","FAILED_DOWNLOAD","FAILED_RELOAD","INVALID_URL","DISCARDED").contains(status))return;
        synchronized(session) {
            if(session.inFlight==null)return;
            if(status.equals("SUCCESSFULLY_LOADED")) {
                session.loaded=session.inFlight.snapshot();
                if(session.loaded!=null)feedback.accept(event.getPlayer(),"Music pack ready. New songs will play on their next start.");
            } else {
                if(status.equals("FAILED_RELOAD"))session.loaded=null;
                feedback.accept(event.getPlayer(),"The resource pack was not loaded. Use Settings > Update now to retry.");
            }
            session.inFlight=null;drain(session);
        }
    }
    private void drain(Session session) {
        Pending next=session.queued;session.queued=null;
        if(next!=null)next.context().executor().execute(()->dispatch(next,next.context().newPromise()));
    }
    void tick() {
        long now=System.currentTimeMillis();
        for(Session session:sessions.values())synchronized(session) {
            if(session.inFlight!=null&&now-session.inFlight.started()>clientTimeout) {
                // A silent client never grants readiness. Do not start an automatic retry loop.
                session.inFlight=null;session.queued=null;
            }
        }
    }
    void forget(UUID id) {
        sessions.remove(id);Channel c=channels.remove(id);
        if(c!=null&&c.isOpen())c.eventLoop().execute(()->{if(c.pipeline().get(HANDLER)!=null)c.pipeline().remove(HANDLER);});
    }
    @Override public void close() {closed=true;metadata.shutdownNow();for(UUID id:List.copyOf(channels.keySet()))forget(id);sessions.clear();}
}
