package com.magmaguy.resourcepackmanager.mixer;
import java.io.File;
public final class Mix {
    private static volatile File file;
    private static volatile String hash;
    public static File getFinalResourcePack(){return file;}
    public static String getFinalSHA1(){return hash;}
    public static void publish(File next,String sha){file=next;hash=sha;}
}
