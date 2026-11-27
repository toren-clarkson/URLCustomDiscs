package com.urlcustomdiscs.workshop;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Player inputs are data, never commands, executable paths, or server-local filenames. */
final class AudioSource {
    record Source(String url,String youtube) {}
    static Source parse(String input) {
        try {
            if(input.length()>2048||input.codePoints().anyMatch(Character::isISOControl))throw new IllegalArgumentException();
            URI uri=URI.create(input.strip());
            if(uri.getHost()==null||uri.getUserInfo()!=null||!Set.of("http","https").contains(uri.getScheme())
                ||uri.getPort()!=-1||uri.getFragment()!=null)throw new IllegalArgumentException();
            String host=uri.getHost().toLowerCase(Locale.ROOT),id=null;
            if(host.equals("youtu.be"))id=uri.getPath().replaceAll("^/|/$","");
            else if(Set.of("youtube.com","www.youtube.com","m.youtube.com","music.youtube.com").contains(host)) {
                if(uri.getPath().equals("/watch")&&uri.getRawQuery()!=null) {
                    for(String part:uri.getRawQuery().split("&")) {
                        String[] pair=part.split("=",2);if(pair.length==2&&pair[0].equals("v")){id=URLDecoder.decode(pair[1],StandardCharsets.UTF_8);break;}
                    }
                } else if(uri.getPath().matches("/(shorts|live|embed)/[A-Za-z0-9_-]{11}/?"))id=uri.getPath().split("/")[2];
                if(id==null)throw new IllegalArgumentException();
            }
            if(id!=null) {
                if(!id.matches("[A-Za-z0-9_-]{11}"))throw new IllegalArgumentException();
                return new Source("https://www.youtube.com/watch?v="+id,id);
            }
            return new Source(uri.toASCIIString(),null);
        } catch(Exception e){throw new IllegalArgumentException("Paste a YouTube video link or a direct public HTTP(S) audio URL. Type cancel to stop.");}
    }
    static void publicHost(URI uri) throws IOException {
        if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getPort()!=-1)
            throw new IOException("Audio redirects must use public HTTP(S) URLs without credentials or custom ports.");
        InetAddress[] addresses=InetAddress.getAllByName(uri.getHost());if(addresses.length==0)throw new IOException("Audio host could not be resolved.");
        for(InetAddress a:addresses) {
            byte[] bytes=a.getAddress();int first=bytes[0]&255,second=bytes.length>1?bytes[1]&255:0;
            if(a.isAnyLocalAddress()||a.isLoopbackAddress()||a.isLinkLocalAddress()||a.isSiteLocalAddress()||a.isMulticastAddress()
                ||(bytes.length==16&&(first&254)==252)
                ||(bytes.length==4&&(first==0||first>=224||(first==100&&second>=64&&second<=127)||(first==169&&second==254))))
                throw new IOException("Audio links must point to the public Internet, not private or local servers.");
        }
    }
    static Path download(String url,Path work,long maxBytes,int timeout) throws IOException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout);URI uri=URI.create(url);
        for(int redirects=0;redirects<=5;redirects++) {
            publicHost(uri);
            HttpURLConnection connection=(HttpURLConnection)uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(10000);connection.setReadTimeout(5000);
            connection.setRequestProperty("User-Agent","URLCustomDiscs-Workshop/3.0.0");
            try {
                int status=connection.getResponseCode();
                if(Set.of(301,302,303,307,308).contains(status)) {
                    String location=connection.getHeaderField("Location");if(location==null)throw new IOException("Audio redirect has no destination.");
                    uri=uri.resolve(location);continue;
                }
                if(status!=200)throw new IOException("Audio host returned HTTP "+status+".");
                if(connection.getContentLengthLong()>maxBytes)throw new IOException("Source audio exceeds the download size limit.");
                Path target=work.resolve("direct-source.audio");
                try(InputStream in=connection.getInputStream();OutputStream out=Files.newOutputStream(target)) {
                    byte[] buffer=new byte[16384];long total=0;int n;
                    while((n=in.read(buffer))!=-1) {
                        if(Thread.currentThread().isInterrupted()||System.nanoTime()>deadline)throw new IOException("Audio download timed out.");
                        total+=n;if(total>maxBytes)throw new IOException("Source audio exceeds the download size limit.");out.write(buffer,0,n);
                    }
                }
                return target;
            } finally {connection.disconnect();}
        }
        throw new IOException("Audio link redirects too many times.");
    }
}
