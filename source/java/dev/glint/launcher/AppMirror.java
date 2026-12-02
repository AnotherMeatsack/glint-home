package dev.glint.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.graphics.Rect;
import android.os.*;
import android.view.accessibility.*;
import java.util.*;
import org.json.*;

/**
 * Claude and ChatGPT, mirrored on Home: while you use either app, Glint's accessibility service reads the conversation
 * that's on screen (the title and the visible messages, never the box you're typing in) so the Widget Stack can show
 * where you are, live, the moment you leave. Opt-in (Glint Settings → Mirror Claude & ChatGPT), on-device only: the text
 * is kept in Glint's private storage, never sent anywhere, and cleared when you turn the mirror off.
 */
final class AppMirror {
  private AppMirror(){}
  static final String PREFS="mirror";
  static final Set<String> APPS=new HashSet<>(Arrays.asList("com.anthropic.claude","com.openai.chatgpt"));

  static final class Line{final String text;final boolean mine;Line(String t,boolean m){text=t;mine=m;}}
  static final class Snapshot{String pkg,title="";final ArrayList<Line> lines=new ArrayList<>();long at,changedAt;
    /** Still answering (a spinner, "Pondering…", a Stop button), or stopped to ask you something (Allow / Deny). */
    boolean working,needs;String ask="";
    boolean live(){return System.currentTimeMillis()-changedAt<2500;}
    /** Your last message, if it's on screen. */
    Line lastMine(){for(int i=lines.size()-1;i>=0;i--)if(lines.get(i).mine)return lines.get(i);return null;}
    /**
     * The reply itself: the assistant's prose after your last message, without the tool chatter in between (Read 3
     * files, Ran a command, file paths, diffs). Falls back to the last prose on screen.
     */
    ArrayList<String> reply(){
      int from=0;for(int i=lines.size()-1;i>=0;i--)if(lines.get(i).mine){from=i+1;break;}
      ArrayList<String> out=new ArrayList<>();
      for(int i=from;i<lines.size();i++){Line l=lines.get(i);if(!l.mine&&prose(l.text))out.add(l.text);}
      if(out.isEmpty())for(int i=lines.size()-1;i>=0&&out.size()<3;i--){Line l=lines.get(i);if(!l.mine&&prose(l.text))out.add(0,l.text);}
      return out;
    }}
  static final java.util.regex.Pattern TOOL=java.util.regex.Pattern.compile("(?i)^([⏺●○◦•✓✔✗✘└├│┃>$#*+-]|\\[|(read|reading|edit(ed|ing)?|wr(ote|ite|iting)|bash|ran|run(ning)?|search(ed|ing)?|grep|glob|updat(e|ed|ing)|creat(e|ed|ing)|fetch(ed|ing)?|web ?(search|fetch)|task|agent|todo|tool|called|calling|using|listed|listing|viewed|viewing|opened|executed|explor(e|ed|ing)|looked|checking|checked|thinking|thought|pondering|working|loading|compacting|summari[sz]ing|show (more|less)|expand|collapse|copy|retry)\\b)");
  static boolean prose(String t){
    if(t.length()<18||t.indexOf(' ')<0)return false;
    if(TOOL.matcher(t).find()&&t.length()<140)return false;
    if(t.matches("(?s).*[/\\\\][\\w.-]+\\.(java|kt|js|ts|py|md|json|xml|sh|swift|gradle|txt)\\b.*")&&t.length()<120)return false;   // file paths
    if(t.matches("^[+−-]\\d+\\s*[−-]\\d+.*"))return false;   // +12 −3
    int letters=0;for(int i=0;i<t.length();i++)if(Character.isLetter(t.charAt(i)))letters++;
    return letters>t.length()*0.55f;
  }
  static final java.util.regex.Pattern WORKING=java.util.regex.Pattern.compile("(?i)(pondering|thinking|working|generating|searching the web|\\d+ running tasks?|^running\\b|^stop( generating| response)?$|compacting)");
  static final java.util.regex.Pattern ASKS=java.util.regex.Pattern.compile("(?i)^(allow|approve|deny|reject|allow once|always allow|allow always|don.t allow|yes,? allow.*|yes|no,? .*|accept|decline)$");

  interface Listener{void mirrored(String pkg);}
  static final ArrayList<Listener> listeners=new ArrayList<>();
  static void listen(Listener l){synchronized(listeners){listeners.add(l);}}
  static void unlisten(Listener l){synchronized(listeners){listeners.remove(l);}}

  static boolean enabled(Context c){return c.getSharedPreferences(EdgeService.PREFS,0).getBoolean("mirror_agents",Edition.PERSONAL);}
  static void setEnabled(Context c,boolean on){c.getSharedPreferences(EdgeService.PREFS,0).edit().putBoolean("mirror_agents",on).apply();if(!on)c.getSharedPreferences(PREFS,0).edit().clear().apply();}

  static final HashMap<String,Long> lastRead=new HashMap<>();
  static final Handler main=new Handler(Looper.getMainLooper());

  /** From the accessibility service: read the app's screen, at most a few times a second. */
  static void onEvent(AccessibilityService s,AccessibilityEvent e){
    CharSequence p=e.getPackageName();if(p==null)return;String pkg=p.toString();
    if(!APPS.contains(pkg)||!enabled(s))return;
    long now=SystemClock.uptimeMillis();Long last=lastRead.get(pkg);
    if(last!=null&&now-last<600){main.removeCallbacksAndMessages(pkg);main.postAtTime(()->read(s,pkg),pkg,last+620);return;}
    lastRead.put(pkg,now);read(s,pkg);
  }

  static void read(AccessibilityService s,String pkg){
    try{
      // A keyboard can move the composer into the middle of the screen. Do not sample
      // anything while it is visible: some apps repeat draft text in non-editable wrappers.
      for(AccessibilityWindowInfo w:s.getWindows())if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD){Rect r=new Rect();w.getBoundsInScreen(r);if(r.height()>0)return;}
      AccessibilityNodeInfo root=null;
      for(AccessibilityWindowInfo w:s.getWindows()){if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;AccessibilityNodeInfo r=w.getRoot();if(r!=null&&pkg.contentEquals(r.getPackageName()==null?"":r.getPackageName())){root=r;break;}}
      if(root==null)return;
      Rect screen=new Rect();root.getBoundsInScreen(screen);int W=Math.max(1,screen.width()),H=Math.max(1,screen.height());
      int composerTop=composerTop(root,screen,0);
      ArrayList<Object[]> found=new ArrayList<>();walk(root,found,0);
      boolean working=false,needs=false;String ask="";
      for(Object[] f:found){String t=((String)f[0]).trim();boolean click=f.length>2&&(Boolean)f[2];
        if(WORKING.matcher(t).find())working=true;
        if(click&&ASKS.matcher(t).matches())needs=true;}
      if(needs)for(Object[] f:found){String t=((String)f[0]).trim();if(t.endsWith("?")&&t.length()<200){ask=t;}}
      found.sort((a,b)->Integer.compare(((Rect)a[1]).top,((Rect)b[1]).top));
      Snapshot snap=new Snapshot();snap.pkg=pkg;snap.at=System.currentTimeMillis();snap.working=working&&!needs;snap.needs=needs;snap.ask=ask;
      for(Object[] f:found){
        String t=((String)f[0]).trim();Rect r=(Rect)f[1];
        if(f.length>2&&(Boolean)f[2]&&t.length()<30)continue;   // buttons aren't conversation
        if(t.length()<2||noise(t))continue;
        if(snap.title.isEmpty()&&r.top<screen.top+H*0.11&&t.length()<80){snap.title=t;continue;}
        if(r.top<screen.top+H*0.09||r.bottom>Math.min(screen.bottom-H*0.05,composerTop))continue;   // toolbars and every wrapper overlapping the composer
        boolean mine=r.left>screen.left+W*0.22&&r.width()<W*0.78;             // right-aligned bubbles are yours
        snap.lines.add(new Line(t,mine));
      }
      while(snap.lines.size()>14)snap.lines.remove(0);
      if(snap.lines.isEmpty())return;
      Snapshot old=load(s,pkg);
      boolean changed=old==null||!same(old,snap)||old.working!=snap.working||old.needs!=snap.needs;
      snap.changedAt=changed?snap.at:old.changedAt;
      save(s,snap);
      if(changed)android.util.Log.i("GlintMirror",pkg+": "+snap.lines.size()+" lines"+(snap.title.isEmpty()?"":", titled"));   // counts only, never the words
      if(changed){ArrayList<Listener> copy;synchronized(listeners){copy=new ArrayList<>(listeners);}for(Listener l:copy)main.post(()->l.mirrored(pkg));}
    }catch(Throwable ignored){}
  }
  static int composerTop(AccessibilityNodeInfo n,Rect screen,int depth){
    if(n==null||depth>40)return screen.bottom;
    int top=screen.bottom;boolean editable=n.isEditable()||n.getClassName()!=null&&n.getClassName().toString().contains("EditText");
    for(AccessibilityNodeInfo.AccessibilityAction a:n.getActionList())if(a.getId()==AccessibilityNodeInfo.ACTION_SET_TEXT)editable=true;
    if(editable&&n.isVisibleToUser()){Rect r=new Rect();n.getBoundsInScreen(r);if(r.top>screen.centerY())top=r.top;}
    for(int k=0;k<n.getChildCount();k++)top=Math.min(top,composerTop(n.getChild(k),screen,depth+1));return top;
  }
  static void walk(AccessibilityNodeInfo n,ArrayList<Object[]> out,int depth){
    if(n==null||depth>40)return;
    if(n.isEditable()||n.isPassword()||n.getClassName()!=null&&n.getClassName().toString().contains("EditText"))return;
    for(AccessibilityNodeInfo.AccessibilityAction a:n.getActionList())if(a.getId()==AccessibilityNodeInfo.ACTION_SET_TEXT)return;
    CharSequence t=n.getText();if((t==null||t.length()==0)&&n.isClickable())t=n.getContentDescription();
    if(t!=null&&t.length()>0&&n.isVisibleToUser()){Rect r=new Rect();n.getBoundsInScreen(r);
      boolean click=n.isClickable();AccessibilityNodeInfo p=n.getParent();if(!click&&p!=null&&p.isClickable()&&p.getChildCount()<=2)click=true;
      out.add(new Object[]{t.toString(),r,click});}
    for(int i=0;i<n.getChildCount();i++)walk(n.getChild(i),out,depth+1);
  }
  static final java.util.regex.Pattern NOISE=java.util.regex.Pattern.compile("(?i)^(reply|message|ask anything|ask chatgpt|reply or hold to talk|chats?|new chat|search|share|copy|retry|edit|more|send|voice|attach|claude|chatgpt|sonnet.*|opus.*|haiku.*|gpt-.*|\\d{1,2}:\\d{2}( ?[ap]m)?)$");
  static boolean noise(String t){return NOISE.matcher(t).matches();}
  static boolean same(Snapshot a,Snapshot b){if(!a.title.equals(b.title)||a.lines.size()!=b.lines.size())return false;for(int i=0;i<a.lines.size();i++)if(!a.lines.get(i).text.equals(b.lines.get(i).text))return false;return true;}

  static void save(Context c,Snapshot s){
    try{JSONArray a=new JSONArray();for(Line l:s.lines)a.put(new JSONObject().put("t",l.text).put("m",l.mine));
      c.getSharedPreferences(PREFS,0).edit().putString(s.pkg,new JSONObject().put("title",s.title).put("at",s.at).put("changed",s.changedAt).put("working",s.working).put("needs",s.needs).put("ask",s.ask).put("lines",a).toString()).apply();}catch(JSONException ignored){}
  }
  static Snapshot load(Context c,String pkg){
    // Old snapshots could include a composer's accessibility wrapper; discard only this cache.
    android.content.SharedPreferences prefs=c.getSharedPreferences(PREFS,0);
    if(prefs.getInt("snapshot_schema",0)<2){prefs.edit().clear().putInt("snapshot_schema",2).apply();return null;}
    String raw=c.getSharedPreferences(PREFS,0).getString(pkg,null);if(raw==null)return null;
    try{JSONObject o=new JSONObject(raw);Snapshot s=new Snapshot();s.pkg=pkg;s.title=o.optString("title");s.at=o.optLong("at");s.changedAt=o.optLong("changed");s.working=o.optBoolean("working");s.needs=o.optBoolean("needs");s.ask=o.optString("ask");
      JSONArray a=o.optJSONArray("lines");for(int i=0;a!=null&&i<a.length();i++){JSONObject l=a.getJSONObject(i);s.lines.add(new Line(l.optString("t"),l.optBoolean("m")));}
      return s;}catch(JSONException e){return null;}
  }
}
