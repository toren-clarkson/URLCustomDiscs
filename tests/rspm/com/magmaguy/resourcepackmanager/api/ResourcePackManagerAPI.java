package com.magmaguy.resourcepackmanager.api;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
public final class ResourcePackManagerAPI {
    public static final Map<String,String> sources=new ConcurrentHashMap<>();
    public static void registerLocalResourcePack(String plugin,String path,boolean encrypts,boolean distributes,boolean zips,String reload){sources.put(plugin,path);}
}
