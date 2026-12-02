package dev.glint.launcher;

import android.graphics.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/**
 * Real icons for Favorites and Frequently Visited, fetched once in the background instead of waiting for a visit.
 * Each site is asked for its own home-screen icon first (apple-touch-icon, then the icons its home page names), so
 * nothing about your bookmarks goes to a third party; only if the site offers none is DuckDuckGo's icon service asked
 * for that one site name. A site that has nothing is not asked again for a week.
 */
final class SafariIcons {
  private SafariIcons(){}
  static final ExecutorService net=Executors.newFixedThreadPool(3,r->{Thread t=new Thread(r,"safari-icons");t.setPriority(Thread.MIN_PRIORITY);return t;});
  static final Set<String> inFlight=Collections.synchronizedSet(new HashSet<>());
  static final Pattern LINK=Pattern.compile("(?is)<link\\b[^>]*>"),REL=Pattern.compile("(?is)\\brel\\s*=\\s*[\"']?([^\"'>]+)"),HREF=Pattern.compile("(?is)\\bhref\\s*=\\s*[\"']?([^\"'\\s>]+)"),SIZES=Pattern.compile("(?is)\\bsizes\\s*=\\s*[\"']?(\\d+)x\\d+");

  static void fetchMissing(SafariStore store,List<SafariStore.Entry> list){
    if(store.privateMode)return;long now=System.currentTimeMillis();
    for(SafariStore.Entry e:list){
      String host=SafariStore.host(e.url);if(host.isEmpty()||store.icon(e.url)!=null)continue;
      if(now-store.prefs.getLong("icon_try:"+host,0)<7L*86400000L||!inFlight.add(host))continue;
      final String url=e.url;
      net.execute(()->{
        Bitmap b=null;try{b=find(host);}catch(Throwable ignored){}
        final Bitmap got=b;store.prefs.edit().putLong("icon_try:"+host,System.currentTimeMillis()).apply();inFlight.remove(host);
        if(got!=null)store.main.post(()->{store.forgetMissing(host);store.putIcon(url,got);store.changedSoon();});
      });
    }
  }

  static Bitmap find(String host){
    Bitmap b=get("https://"+host+"/apple-touch-icon.png",48);if(b!=null)return b;
    // The home page's own <link rel=icon> tags: prefer apple-touch-icon, then the largest size listed.
    String page=text("https://"+host+"/");
    if(page!=null){String best=null;int bestScore=-1;Matcher m=LINK.matcher(page);
      while(m.find()){String tag=m.group();Matcher r=REL.matcher(tag),h=HREF.matcher(tag);if(!r.find()||!h.find())continue;String rel=r.group(1).toLowerCase(Locale.ROOT);
        if(!rel.contains("icon"))continue;String href=h.group(1).replace("&amp;","&");if(href.endsWith(".svg")||href.startsWith("data:"))continue;
        Matcher s=SIZES.matcher(tag);int size=s.find()?Integer.parseInt(s.group(1)):rel.contains("apple")?180:32;int score=size+(rel.contains("apple")?1000:0);
        if(score>bestScore){bestScore=score;best=href;}}
      if(best!=null)try{b=get(new URL(new URL("https://"+host+"/"),best).toString(),32);if(b!=null)return b;}catch(Exception ignored){}
    }
    String bare=host.startsWith("www.")?host.substring(4):host;
    return get("https://icons.duckduckgo.com/ip3/"+bare+".ico",16);
  }

  static HttpURLConnection open(String u)throws IOException{
    HttpURLConnection c=(HttpURLConnection)new URL(u).openConnection();c.setConnectTimeout(5000);c.setReadTimeout(6000);c.setInstanceFollowRedirects(true);
    c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36");return c;
  }
  static Bitmap get(String u,int min){
    if(!u.startsWith("https://"))return null;
    try{HttpURLConnection c=open(u);try{if(c.getResponseCode()!=200)return null;String type=String.valueOf(c.getContentType());if(type.contains("svg")||type.contains("html"))return null;
      byte[] data=read(c.getInputStream(),600_000);if(data==null)return null;Bitmap b=BitmapFactory.decodeByteArray(data,0,data.length);
      return b!=null&&b.getWidth()>=min&&b.getHeight()>=min?b:null;}finally{c.disconnect();}}catch(Exception e){return null;}
  }
  static String text(String u){
    try{HttpURLConnection c=open(u);try{if(c.getResponseCode()!=200)return null;byte[] d=read(c.getInputStream(),160_000);return d==null?null:new String(d,"UTF-8");}finally{c.disconnect();}}catch(Exception e){return null;}
  }
  /** Reads at most `max` bytes (a page's head is enough; a huge icon is refused). */
  static byte[] read(InputStream in,int max)throws IOException{
    ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] buf=new byte[16384];int n;
    while((n=in.read(buf))>0){o.write(buf,0,n);if(o.size()>=max)break;}return o.toByteArray();
  }
}
