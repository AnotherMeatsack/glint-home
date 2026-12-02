package dev.glint.launcher;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/**
 * Reads bookmarks exported from another browser: Chrome's own Bookmarks file (JSON) or the standard bookmarks HTML
 * every browser exports (Chrome, Edge, Firefox, Safari on a Mac). Folders are kept by name; Chrome's bookmarks bar
 * becomes Favorites, as when you move from Chrome to Safari on a Mac. Only bookmarks, never passwords or cookies.
 */
final class SafariImport {
  private SafariImport(){}

  static ArrayList<SafariStore.Entry> parse(byte[] data){
    String s=new String(data,StandardCharsets.UTF_8).trim();
    if(s.startsWith("{"))try{return chrome(new JSONObject(s));}catch(JSONException ignored){}
    return html(s);
  }

  // Chrome's profile file: {"roots":{"bookmark_bar":{children:[...]}, "other":{...}, "synced":{...}}}
  static ArrayList<SafariStore.Entry> chrome(JSONObject o)throws JSONException{
    ArrayList<SafariStore.Entry> out=new ArrayList<>();JSONObject roots=o.getJSONObject("roots");
    walk(roots.optJSONObject("bookmark_bar"),"",out);
    walk(roots.optJSONObject("other"),"Other Bookmarks",out);
    walk(roots.optJSONObject("synced"),"Mobile Bookmarks",out);
    return out;
  }
  static void walk(JSONObject n,String folder,ArrayList<SafariStore.Entry> out){
    if(n==null)return;JSONArray kids=n.optJSONArray("children");if(kids==null)return;
    for(int i=0;i<kids.length();i++){JSONObject k=kids.optJSONObject(i);if(k==null)continue;
      if("url".equals(k.optString("type")))add(out,k.optString("url"),k.optString("name"),folder,chromeTime(k.optString("date_added")));
      else if("folder".equals(k.optString("type")))walk(k,k.optString("name","Folder"),out);}
  }
  /** Chrome stores microseconds since 1601. */
  static long chromeTime(String v){try{long us=Long.parseLong(v);return us/1000-11644473600000L;}catch(Exception e){return System.currentTimeMillis();}}

  // The Netscape bookmark file: <DL><DT><H3 PERSONAL_TOOLBAR_FOLDER="true">Bar</H3><DL><DT><A HREF=...>Name</A>...
  static final Pattern TOKEN=Pattern.compile("(?is)<h3([^>]*)>(.*?)</h3>|<a\\s([^>]*)>(.*?)</a>|<dl[^>]*>|</dl>");
  static final Pattern HREF=Pattern.compile("(?is)href\\s*=\\s*\"([^\"]*)\""),ADDED=Pattern.compile("(?is)add_date\\s*=\\s*\"(\\d+)\"");
  static ArrayList<SafariStore.Entry> html(String s){
    ArrayList<SafariStore.Entry> out=new ArrayList<>();ArrayDeque<String> stack=new ArrayDeque<>();String pending=null;int depth=0;
    Matcher m=TOKEN.matcher(s);
    while(m.find()){String t=m.group();
      if(m.group(1)!=null){String name=text(m.group(2));pending=m.group(1).toLowerCase(Locale.ROOT).contains("personal_toolbar_folder")?"":name;}
      else if(m.group(3)!=null){Matcher h=HREF.matcher(m.group(3));if(!h.find())continue;Matcher d=ADDED.matcher(m.group(3));long at=d.find()?Long.parseLong(d.group(1))*1000:System.currentTimeMillis();
        add(out,unescape(h.group(1)),text(m.group(4)),stack.isEmpty()?"":stack.peek(),at);}
      else if(t.regionMatches(true,0,"<dl",0,3)){depth++;if(depth>1)stack.push(pending==null?(stack.isEmpty()?"":stack.peek()):pending);pending=null;}
      else{if(depth>1&&!stack.isEmpty())stack.pop();depth=Math.max(0,depth-1);}
    }
    return out;
  }
  static String text(String h){return unescape(h.replaceAll("(?s)<[^>]*>","")).trim();}
  static String unescape(String s){return s.replace("&quot;","\"").replace("&#39;","'").replace("&lt;","<").replace("&gt;",">").replace("&amp;","&");}

  static void add(ArrayList<SafariStore.Entry> out,String url,String title,String folder,long at){
    if(url==null||!(url.startsWith("https://")||url.startsWith("http://")))return;   // no javascript: bookmarklets, chrome:// pages or files
    SafariStore.Entry e=new SafariStore.Entry(SafariStore.upgrade(url),title,at,0);e.folder=folder==null?"":folder;out.add(e);
  }
}
