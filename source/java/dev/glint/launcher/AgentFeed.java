package dev.glint.launcher;
import android.content.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** Small, explicit USB-synced briefs. No account tokens, cloud proxy, or automatic sending. */
final class AgentFeed {
 static final class Brief {String provider,title,preview,url,source,scope,status;long updated;}
 static JSONObject read(Context c){try{File f=new File(c.getExternalFilesDir(null),"live-agents.json");if(!f.isFile()||f.length()>65536)return new JSONObject();try(FileInputStream in=new FileInputStream(f)){return new JSONObject(new String(HomeImport.read(in,65536),StandardCharsets.UTF_8));}}catch(Exception e){android.util.Log.w("GlintAgents","Brief unavailable: "+e.toString());return new JSONObject();}}
 static Brief brief(JSONObject root,String provider){JSONArray items=root.optJSONArray("agents");if(items==null)return null;for(int i=0;i<items.length();i++){JSONObject o=items.optJSONObject(i);if(o==null||!provider.equals(o.optString("provider")))continue;Brief b=new Brief();b.provider=provider;b.title=limit(o.optString("title"),140);b.preview=limit(o.optString("preview"),650);b.source=limit(o.optString("source"),60);b.scope=o.optString("scope");b.status=o.optString("status","unknown");b.updated=o.optLong("updatedAt",0);String url=o.optString("url");b.url=validUrl(provider,url)?url:"";return b;}return null;}
 static String limit(String s,int max){s=s.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]","").trim();return s.substring(0,Math.min(max,s.length()));}
 static boolean validUrl(String provider,String url){return provider.equals("ChatGPT")?url.matches("https://chatgpt\\.com/c/[a-zA-Z0-9-]+") : url.matches("https://claude\\.ai/chat/[a-zA-Z0-9-]+");}
 static String age(long time){if(time<=0)return "Time unavailable";long minutes=Math.max(0,(System.currentTimeMillis()-time)/60000);if(minutes<1)return "just now";if(minutes<60)return minutes+" min ago";if(minutes<1440)return (minutes/60)+" hr ago";return (minutes/1440)+" d ago";}
}
