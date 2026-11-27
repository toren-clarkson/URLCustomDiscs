package com.urlcustomdiscs.workshop;

import java.util.*;

/** Prevent a second use packet from undoing the insertion that just succeeded. */
final class JukeboxUseGuard<K> {
    private final Map<K,Long> until=new HashMap<>();
    void inserted(K key,long now){until.put(key,now+600);}
    boolean canEject(K key,long now){Long end=until.get(key);if(end==null)return true;if(now<end){until.put(key,now+600);return false;}until.remove(key);return true;}
    void prune(long now){until.values().removeIf(end->end<=now);}
}
