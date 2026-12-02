package dev.glint.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.*;

/**
 * Safari's on-device memory: open tabs (URL and title), bookmarks (shown as Favorites), history, favicons and a few
 * preferences. Everything is plain JSON in getFilesDir()/safari; nothing leaves the phone. Private Browsing reads
 * bookmarks but never writes history, tabs or icons.
 */
final class SafariStore {
  static final class Entry {
    String url,title;long time;int visits;String folder="";   // "" = Favorites
    Entry(String url,String title,long time,int visits){this.url=url;this.title=title==null?"":title;this.time=time;this.visits=visits;}
    JSONObject json()throws JSONException{JSONObject o=new JSONObject().put("u",url).put("t",title).put("d",time).put("v",visits);if(folder!=null&&!folder.isEmpty())o.put("f",folder);return o;}
    static Entry from(JSONObject o){Entry e=new Entry(o.optString("u"),o.optString("t"),o.optLong("d"),o.optInt("v",1));e.folder=o.optString("f","");return e;}
    String label(){return title==null||title.trim().isEmpty()?displayHost(url):title.trim();}
  }
  static final class SavedTab{String url,title;long id;SavedTab(long id,String url,String title){this.id=id;this.url=url;this.title=title;}}

  static final String[] ENGINES={"Google","Bing","DuckDuckGo","Ecosia","Yahoo"};
  static final String[] ENGINE_URLS={"https://www.google.com/search?q=","https://www.bing.com/search?q=","https://duckduckgo.com/?q=","https://www.ecosia.org/search?q=","https://search.yahoo.com/search?p="};

  private static SafariStore instance;
  static synchronized SafariStore get(Context c){if(instance==null)instance=new SafariStore(c.getApplicationContext());return instance;}

  final String HIST=profile.isEmpty()?"history.json":"history-"+profile+".json";
  final Context app;final File dir,iconDir;final SharedPreferences prefs;boolean privateMode;
  final ArrayList<Entry> bookmarks=new ArrayList<>(),history=new ArrayList<>();
  long bookmarksStamp;
  final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"safari-store");t.setPriority(Thread.MIN_PRIORITY);return t;});
  final Handler main=new Handler(Looper.getMainLooper());
  final LruCache<String,Bitmap> icons=new LruCache<String,Bitmap>(4*1024*1024){@Override protected int sizeOf(String k,Bitmap b){return b.getByteCount();}};
  final HashSet<String> missingIcons=new HashSet<>();
  final ArrayList<Runnable> listeners=new ArrayList<>();

  private SafariStore(Context c){
    group=c.getSharedPreferences("safari",0).getString(pk("group"),"");
    app=c;dir=new File(c.getFilesDir(),"safari");iconDir=new File(dir,"icons");dir.mkdirs();iconDir.mkdirs();prefs=c.getSharedPreferences("safari",0);
    readBookmarks();
    for(JSONObject o:readArray(HIST))history.add(Entry.from(o));
    if(!prefs.getBoolean("seeded",false)){
      prefs.edit().putBoolean("seeded",true).apply();
      if(bookmarks.isEmpty()){
        String[][] seed={{"https://www.google.com/","Google"},{"https://www.youtube.com/","YouTube"},{"https://en.wikipedia.org/","Wikipedia"},{"https://www.reddit.com/","Reddit"}};
        long now=System.currentTimeMillis();for(String[] s:seed)bookmarks.add(new Entry(s[0],s[1],now,0));saveBookmarks();
      }
    }
  }

  void listen(Runnable r){listeners.add(r);} void unlisten(Runnable r){listeners.remove(r);}
  void changed(){for(Runnable r:new ArrayList<>(listeners))r.run();}

  // ---------------------------------------------------------------------------------------------------------------
  // Files
  ArrayList<JSONObject> readArray(String name){
    ArrayList<JSONObject> out=new ArrayList<>();File f=new File(dir,name);if(!f.exists())return out;
    try(InputStream in=new FileInputStream(f)){byte[] b=readAll(in);JSONArray a=new JSONArray(new String(b,StandardCharsets.UTF_8));for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o!=null)out.add(o);}}catch(Exception ignored){}
    return out;
  }
  static byte[] readAll(InputStream in)throws IOException{ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;while((n=in.read(b))>0)o.write(b,0,n);return o.toByteArray();}
  void writeLater(String name,String body){io.execute(()->{File tmp=new File(dir,name+".tmp");try(OutputStream out=new FileOutputStream(tmp)){out.write(body.getBytes(StandardCharsets.UTF_8));}catch(IOException e){return;}tmp.renameTo(new File(dir,name));});}
  static String array(List<Entry> list){JSONArray a=new JSONArray();for(Entry e:list){try{a.put(e.json());}catch(JSONException ignored){}}return a.toString();}

  void readBookmarks(){File f=new File(dir,"bookmarks.json");bookmarksStamp=f.lastModified();bookmarks.clear();for(JSONObject o:readArray("bookmarks.json"))bookmarks.add(Entry.from(o));}
  /** Another process (Private Browsing) may have changed bookmarks. */
  void refreshIfChanged(){File f=new File(dir,"bookmarks.json");if(f.lastModified()!=bookmarksStamp){readBookmarks();changed();}}
  void saveBookmarks(){String body=array(bookmarks);File f=new File(dir,"bookmarks.json");io.execute(()->{File tmp=new File(dir,"bookmarks.json.tmp");try(OutputStream out=new FileOutputStream(tmp)){out.write(body.getBytes(StandardCharsets.UTF_8));}catch(IOException e){return;}tmp.renameTo(f);long m=f.lastModified();main.post(()->bookmarksStamp=m);});}

  // ---------------------------------------------------------------------------------------------------------------
  // Bookmarks
  Entry bookmark(String url){if(url==null)return null;String k=key(url);for(Entry e:bookmarks)if(key(e.url).equals(k))return e;return null;}
  boolean isBookmarked(String url){return bookmark(url)!=null;}
  void addBookmark(String url,String title){if(url==null||isBookmarked(url))return;bookmarks.add(new Entry(url,title,System.currentTimeMillis(),0));saveBookmarks();changed();}
  void removeBookmark(String url){Entry e=bookmark(url);if(e!=null){bookmarks.remove(e);saveBookmarks();changed();}}
  /** Bookmarks shown as Favorites on the start page (not in a folder). */
  ArrayList<Entry> favorites(){ArrayList<Entry> out=new ArrayList<>();for(Entry e:bookmarks)if(e.folder==null||e.folder.isEmpty())out.add(e);return out;}
  /** Folder names in the order they first appear. */
  ArrayList<String> folders(){ArrayList<String> out=new ArrayList<>();for(Entry e:bookmarks)if(e.folder!=null&&!e.folder.isEmpty()&&!out.contains(e.folder))out.add(e.folder);return out;}
  /** Adds bookmarks from another browser, skipping ones already here. Returns how many were added. */
  int importBookmarks(List<Entry> in){int n=0;HashSet<String> have=new HashSet<>();for(Entry e:bookmarks)have.add(key(e.url));
    for(Entry e:in){if(have.add(key(e.url))){bookmarks.add(e);n++;}}if(n>0){saveBookmarks();changed();}return n;}
  /** CSS selectors of items hidden on a site with Hide Distracting Items. */
  ArrayList<String> hidden(String host){ArrayList<String> out=new ArrayList<>();try{JSONArray a=new JSONArray(prefs.getString("hide:"+host,"[]"));for(int i=0;i<a.length();i++)out.add(a.getString(i));}catch(JSONException ignored){}return out;}
  void setHidden(String host,List<String> list){if(list.isEmpty())prefs.edit().remove("hide:"+host).apply();else prefs.edit().putString("hide:"+host,new JSONArray(list).toString()).apply();}
  boolean blockTrackers(){return prefs.getBoolean("trackers",true);}
  void setBlockTrackers(boolean b){prefs.edit().putBoolean("trackers",b).apply();}
  void moveBookmark(int from,int to){if(from<0||from>=bookmarks.size()||to<0||to>=bookmarks.size())return;bookmarks.add(to,bookmarks.remove(from));saveBookmarks();changed();}

  // ---------------------------------------------------------------------------------------------------------------
  // History (newest first). Private Browsing never records.
  boolean historyDirty;
  final Runnable flushHistory=()->{historyDirty=false;writeLater(HIST,array(history));};
  void visit(String url,String title){
    if(privateMode||url==null||!(url.startsWith("http://")||url.startsWith("https://")))return;
    long now=System.currentTimeMillis();Entry found=null;String k=key(url);
    for(int i=0;i<Math.min(history.size(),400);i++){Entry e=history.get(i);if(key(e.url).equals(k)){found=e;history.remove(i);break;}}
    if(found==null){for(int i=400;i<history.size();i++){Entry e=history.get(i);if(key(e.url).equals(k)){found=e;history.remove(i);break;}}}
    if(found==null)found=new Entry(url,title,now,0);
    // A reload or redirect within a few seconds is not a new visit.
    if(now-found.time>4000||found.visits==0)found.visits++;
    found.time=now;found.url=url;if(title!=null&&!title.isEmpty())found.title=title;
    history.add(0,found);while(history.size()>3000)history.remove(history.size()-1);
    scheduleHistory();
  }
  void title(String url,String title){if(privateMode||url==null||title==null||title.isEmpty())return;String k=key(url);for(int i=0;i<Math.min(30,history.size());i++){Entry e=history.get(i);if(key(e.url).equals(k)){if(!title.equals(e.title)){e.title=title;scheduleHistory();}return;}}}
  void scheduleHistory(){if(historyDirty)return;historyDirty=true;main.postDelayed(flushHistory,1500);}
  void deleteHistory(String url){String k=key(url);boolean any=false;for(Iterator<Entry> it=history.iterator();it.hasNext();){if(key(it.next().url).equals(k)){it.remove();any=true;}}if(any){scheduleHistory();changed();}}
  void clearHistory(long since){
    if(since<=0)history.clear();else for(Iterator<Entry> it=history.iterator();it.hasNext();)if(it.next().time>=since)it.remove();
    main.removeCallbacks(flushHistory);historyDirty=false;writeLater(HIST,array(history));
    if(since<=0){icons.evictAll();missingIcons.clear();io.execute(()->{File[] fs=iconDir.listFiles();if(fs!=null)for(File f:fs)f.delete();});}
    changed();
  }
  /** Pages visited most, excluding Favorites; most recent wins ties. */
  ArrayList<Entry> frequent(int max){
    HashMap<String,Entry> byKey=new HashMap<>();ArrayList<Entry> order=new ArrayList<>();long cutoff=System.currentTimeMillis()-60L*86400_000L;
    for(Entry e:history){if(e.time<cutoff)break;String k=key(e.url);if(isBookmarked(e.url))continue;Entry x=byKey.get(k);if(x==null){x=new Entry(e.url,e.title,e.time,e.visits);byKey.put(k,x);order.add(x);}else x.visits+=e.visits;}
    Collections.sort(order,(a,b)->a.visits!=b.visits?b.visits-a.visits:Long.compare(b.time,a.time));
    ArrayList<Entry> out=new ArrayList<>();for(Entry e:order){if(out.size()>=max)break;out.add(e);}return out;
  }
  /** Bookmarks then history whose title or address contains every word of the query. */
  ArrayList<Entry> search(String q,int max){
    ArrayList<Entry> out=new ArrayList<>();String[] words=q.toLowerCase(Locale.ROOT).trim().split("\\s+");if(q.trim().isEmpty())return out;HashSet<String> seen=new HashSet<>();
    for(int pass=0;pass<2;pass++){List<Entry> src=pass==0?bookmarks:history;
      for(Entry e:src){if(out.size()>=max)break;String hay=(e.title+" "+stripScheme(e.url)).toLowerCase(Locale.ROOT);boolean all=true;for(String w:words)if(!hay.contains(w)){all=false;break;}
        if(all&&seen.add(key(e.url)))out.add(e);}}
    return out;
  }
  /** Inline completion: the best visited host that starts with what was typed. */
  String complete(String typed){
    String t=typed.toLowerCase(Locale.ROOT);if(t.isEmpty()||t.contains(" ")||t.contains("/"))return null;
    HashMap<String,Integer> score=new HashMap<>();
    for(Entry e:bookmarks){String h=displayHost(e.url).toLowerCase(Locale.ROOT);if(h.startsWith(t))score.merge(h,50,Integer::sum);}
    int n=0;for(Entry e:history){if(++n>1500)break;String h=displayHost(e.url).toLowerCase(Locale.ROOT);if(h.startsWith(t))score.merge(h,Math.max(1,e.visits),Integer::sum);}
    String best=null;int bs=0;for(Map.Entry<String,Integer> e:score.entrySet())if(e.getValue()>bs||(e.getValue()==bs&&best!=null&&e.getKey().length()<best.length())){best=e.getKey();bs=e.getValue();}
    return best;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Tabs (normal browsing only)
  void saveTabs(List<SafariTab> tabs,int active){
    if(privateMode)return;JSONArray a=new JSONArray();
    for(SafariTab t:tabs){try{a.put(new JSONObject().put("id",t.id).put("u",t.url==null?"":t.url).put("t",t.title==null?"":t.title));}catch(JSONException ignored){}}
    prefs.edit().putInt(pk("active"+group),active).apply();writeLater(tabsFile(group),a.toString());
  }
  ArrayList<SavedTab> loadTabs(){return loadTabs(group);}
  ArrayList<SavedTab> loadTabs(String g){ArrayList<SavedTab> out=new ArrayList<>();for(JSONObject o:readArray(tabsFile(g))){String u=o.optString("u");out.add(new SavedTab(o.optLong("id"),u.isEmpty()?null:u,o.optString("t")));}return out;}
  int activeTab(){return prefs.getInt(pk("active"+group),0);}

  // ---------------------------------------------------------------------------------------------------------------
  // Profiles and Tab Groups. A profile (Work) runs in its own process with its own cookies and logins, history and
  // tabs; bookmarks are shared. Each profile has the default "Tabs" group plus any named Tab Groups.
  static String profile="";
  String group="";
  static String pk(String k){return profile.isEmpty()?k:profile+"_"+k;}
  String tabsFile(String g){return "tabs"+(profile.isEmpty()?"":"-"+profile)+(g.isEmpty()?"":"-g"+g)+".json";}
  /** {id, name} pairs, oldest first. */
  ArrayList<String[]> groups(){ArrayList<String[]> out=new ArrayList<>();try{JSONArray a=new JSONArray(prefs.getString(pk("groups"),"[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);out.add(new String[]{o.getString("id"),o.optString("n","Tab Group")});}}catch(JSONException ignored){}return out;}
  void saveGroups(List<String[]> list){JSONArray a=new JSONArray();try{for(String[] g:list)a.put(new JSONObject().put("id",g[0]).put("n",g[1]));}catch(JSONException ignored){}prefs.edit().putString(pk("groups"),a.toString()).apply();}
  String groupName(String id){if(id.isEmpty())return "Tabs";for(String[] g:groups())if(g[0].equals(id))return g[1];return "Tabs";}
  String addGroup(String name){ArrayList<String[]> l=groups();String id=Long.toString(System.currentTimeMillis(),36);l.add(new String[]{id,name});saveGroups(l);return id;}
  void renameGroup(String id,String name){ArrayList<String[]> l=groups();for(String[] g:l)if(g[0].equals(id))g[1]=name;saveGroups(l);}
  void deleteGroup(String id){ArrayList<String[]> l=groups();l.removeIf(g->g[0].equals(id));saveGroups(l);new File(dir,tabsFile(id)).delete();prefs.edit().remove(pk("active"+id)).apply();}
  void setGroup(String id){group=id;prefs.edit().putString(pk("group"),id).apply();}
  /** Writes a set of tabs straight into a group (used to move tabs into a new group). */
  void saveTabsTo(String g,List<SafariTab> tabs,int active){String was=group;group=g;saveTabs(tabs,active);group=was;}

  // ---------------------------------------------------------------------------------------------------------------
  // Favicons, by host
  Bitmap icon(String url){
    String h=host(url);if(h.isEmpty())return null;Bitmap b=icons.get(h);if(b!=null||missingIcons.contains(h))return b;
    File f=new File(iconDir,Integer.toHexString(h.hashCode())+".png");
    if(f.exists()){b=BitmapFactory.decodeFile(f.getPath());if(b!=null){icons.put(h,b);return b;}}
    missingIcons.add(h);return null;
  }
  void forgetMissing(String host){missingIcons.remove(host);}
  /** Many icons may land at once: one rebuild for all of them. */
  final Runnable changedNow=this::changed;
  void changedSoon(){main.removeCallbacks(changedNow);main.postDelayed(changedNow,350);}
  void putIcon(String url,Bitmap b){
    String h=host(url);if(h.isEmpty()||b==null||b.getWidth()<8)return;
    Bitmap old=icons.get(h);if(old!=null&&old.getWidth()>=b.getWidth()&&old.getWidth()>=64)return;
    int s=Math.min(180,Math.max(b.getWidth(),b.getHeight()));/* sharp on the start page tiles */Bitmap scaled=b.getWidth()==s&&b.getHeight()==s?b.copy(Bitmap.Config.ARGB_8888,false):Bitmap.createScaledBitmap(b,s,s,true);
    icons.put(h,scaled);missingIcons.remove(h);
    if(privateMode)return;
    File f=new File(iconDir,Integer.toHexString(h.hashCode())+".png");io.execute(()->{try(OutputStream out=new FileOutputStream(f)){scaled.compress(Bitmap.CompressFormat.PNG,100,out);}catch(Exception ignored){}});
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Preferences
  int engine(){return Math.max(0,Math.min(ENGINES.length-1,prefs.getInt("engine",0)));}
  void setEngine(int i){prefs.edit().putInt("engine",i).apply();}
  String searchUrl(String q){return ENGINE_URLS[engine()]+Uri.encode(q.trim());}
  boolean showFrequent(){return prefs.getBoolean("frequent",true);}
  void setShowFrequent(boolean b){prefs.edit().putBoolean("frequent",b).apply();changed();}
  boolean blockPopups(){return prefs.getBoolean("popups",true);}
  void setBlockPopups(boolean b){prefs.edit().putBoolean("popups",b).apply();}
  int zoom(String url){String h=host(url);return h.isEmpty()?100:prefs.getInt("zoom:"+h,100);}
  void setZoom(String url,int z){String h=host(url);if(h.isEmpty()||privateMode)return;if(z==100)prefs.edit().remove("zoom:"+h).apply();else prefs.edit().putInt("zoom:"+h,z).apply();}
  /** Remembers whether the user last left Safari in Private Browsing. */
  boolean lastPrivate(){return prefs.getBoolean("last_private",false);}
  void setLastPrivate(boolean b){prefs.edit().putBoolean("last_private",b).apply();}

  // ---------------------------------------------------------------------------------------------------------------
  // Address helpers
  static String host(String url){if(url==null)return "";try{String h=Uri.parse(url).getHost();return h==null?"":h.toLowerCase(Locale.ROOT);}catch(Exception e){return "";}}
  static String displayHost(String url){String h=host(url);if(h.startsWith("www."))h=h.substring(4);else if(h.startsWith("m.")&&h.indexOf('.',2)>0)h=h.substring(2);return h.isEmpty()?(url==null?"":stripScheme(url)):h;}
  static String stripScheme(String url){if(url==null)return "";String s=url.replaceFirst("^[a-zA-Z][a-zA-Z0-9+.-]*://","");if(s.startsWith("www."))s=s.substring(4);if(s.endsWith("/"))s=s.substring(0,s.length()-1);return s;}
  /** Identity used to de-duplicate pages: scheme, www and trailing slash don't matter. */
  static String key(String url){String s=stripScheme(url).toLowerCase(Locale.ROOT);int hash=s.indexOf('#');if(hash>=0)s=s.substring(0,hash);if(s.endsWith("/"))s=s.substring(0,s.length()-1);return s;}
  static boolean web(String url){return url!=null&&(url.startsWith("https://")||url.startsWith("http://"));}

  /** Turns what was typed into an address or a search. Never returns javascript:, file: or content: URLs. */
  String resolve(String typed){
    String t=typed.trim();if(t.isEmpty())return null;
    String lower=t.toLowerCase(Locale.ROOT);
    if(lower.startsWith("https://"))return t;
    if(lower.startsWith("http://"))return upgrade(t);
    if(lower.equals("about:blank"))return "about:blank";
    if(!t.contains(" ")){
      if(lower.matches("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?(/.*)?$"))return "https://"+t;
      if(lower.matches("^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z][a-z0-9-]{1,62}(:\\d+)?([/?#].*)?$")&&!lower.matches(".*\\.(txt|jpg|png|pdf)$"))return "https://"+t;
    }
    return searchUrl(t);
  }
  /** Glint does not allow cleartext traffic, so http pages are asked for over HTTPS instead. */
  static String upgrade(String url){if(url!=null&&url.regionMatches(true,0,"http://",0,7))return "https://"+url.substring(7);return url;}
  /** If the address is one of our search engines' result pages, the words searched for. */
  static String searchTerms(String url){
    if(url==null)return null;
    try{Uri u=Uri.parse(url);String h=u.getHost();if(h==null)return null;h=h.toLowerCase(Locale.ROOT);String p=u.getPath()==null?"":u.getPath();
      if((h.contains("google.")&&p.startsWith("/search"))||(h.endsWith("bing.com")&&p.startsWith("/search"))||(h.endsWith("ecosia.org")&&p.startsWith("/search")))return u.getQueryParameter("q");
      if(h.endsWith("duckduckgo.com"))return u.getQueryParameter("q");
      if(h.endsWith("search.yahoo.com"))return u.getQueryParameter("p");
    }catch(Exception ignored){}
    return null;
  }
}
