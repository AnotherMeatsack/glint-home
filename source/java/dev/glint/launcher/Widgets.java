package dev.glint.launcher;

import android.app.Activity;
import android.appwidget.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.SizeF;
import android.view.*;
import java.util.*;

/**
 * The Smart Stack's contents: Glint's own widgets plus any app's Android widgets, in the user's order.
 * Hosting follows the platform flow: allocate → bind (with the system consent prompt if needed) →
 * the app's own configuration screen → page. Removing a page releases its widget ID.
 */
final class Widgets {
  static final int HOST_ID=0x524F5345;   // "ROSE"
  static final int REQ_BIND=41,REQ_CONFIG=42;
  static final String KEY="stack_pages_v1";
  static final String[] DEFAULT={"today","weather","inbox","music","light","focus"};
  static final String[][] ROSE={
    {"today","Today","Up next from your calendars, the date and today's light"},
    {"weather","Weather","The sky right now, live, with the next hours"},
    {"assistants","Codex & Claude","The latest request or update from each workspace"},
    {"inbox","Notifications","The three latest notifications"},
    {"music","Now Playing","What's playing, with controls"},
    {"light","Light","Where the sun is now, golden and blue hour"},
    {"focus","Focus","Do Not Disturb in one tap"},
    {"memories","Memories","A photo from this day in past years"}};

  interface Done{void changed();}
  final Activity a;final AppWidgetHost host;final AppWidgetManager mgr;final SharedPreferences prefs;Done done;
  int pendingId=-1;AppWidgetProviderInfo pendingInfo;

  Widgets(Activity a,Done done){
    this.a=a;this.done=done;
    host=new AppWidgetHost(a.getApplicationContext(),HOST_ID);
    mgr=AppWidgetManager.getInstance(a);
    prefs=a.getSharedPreferences("studio",0);
  }
  void start(){try{host.startListening();}catch(Exception ignored){}}
  void stop(){try{host.stopListening();}catch(Exception ignored){}}

  // ---------------- page list ----------------

  ArrayList<String> pages(){
    ArrayList<String> out=new ArrayList<>();
    String saved=prefs.getString(KEY,null);
    if(saved!=null)for(String s:saved.split(","))if(!s.isEmpty())out.add(s);
    boolean retired=out.removeAll(Collections.singleton("studio"));
    if(out.isEmpty())out.addAll(Arrays.asList(DEFAULT));
    if(retired)save(out);
    // Claude and ChatGPT become one card, once, where the first of them was.
    if(!prefs.getBoolean("assistants_v1",false)){prefs.edit().putBoolean("assistants_v1",true).apply();int at=Math.min(out.indexOf("claude")<0?Integer.MAX_VALUE:out.indexOf("claude"),out.indexOf("chatgpt")<0?Integer.MAX_VALUE:out.indexOf("chatgpt"));
      out.remove("claude");out.remove("chatgpt");if(at!=Integer.MAX_VALUE&&!out.contains("assistants")){out.add(Math.min(at,out.size()),"assistants");}save(out);}
    // Weather joins the stack once, second from the top.
    if(!prefs.getBoolean("weather_page_v1",false)){prefs.edit().putBoolean("weather_page_v1",true).apply();if(!out.contains("weather")){out.add(Math.min(1,out.size()),"weather");save(out);}}
    // Drop hosted widgets whose provider vanished (app uninstalled).
    out.removeIf(p->p.startsWith("aw:")&&mgr.getAppWidgetInfo(id(p))==null);
    return out;
  }
  void save(List<String> pages){prefs.edit().putString(KEY,TextUtils.join(",",pages)).apply();}
  static int id(String page){try{return Integer.parseInt(page.substring(3));}catch(Exception e){return -1;}}

  void remove(String page){
    ArrayList<String> p=pages();p.remove(page);
    if(page.startsWith("aw:"))try{host.deleteAppWidgetId(id(page));}catch(Exception ignored){}
    save(p);done.changed();
  }
  void addGlint(String key){ArrayList<String> p=pages();if(!p.contains(key)){p.add(key);save(p);done.changed();}}
  void move(String page,int delta){ArrayList<String> p=pages();int i=p.indexOf(page),j=i+delta;if(i<0||j<0||j>=p.size())return;p.add(j,p.remove(i));save(p);done.changed();}

  static String title(String key){for(String[] r:ROSE)if(r[0].equals(key))return r[1];return key;}

  // ---------------- Android widgets ----------------

  /** Home-screen widgets offered by installed apps, grouped by app label. */
  TreeMap<String,ArrayList<AppWidgetProviderInfo>> providers(){
    TreeMap<String,ArrayList<AppWidgetProviderInfo>> out=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    PackageManager pm=a.getPackageManager();
    for(AppWidgetProviderInfo i:mgr.getInstalledProviders()){
      if((i.widgetCategory&AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)==0)continue;
      String app;try{app=pm.getApplicationLabel(pm.getApplicationInfo(i.provider.getPackageName(),0)).toString();}catch(Exception e){app=i.provider.getPackageName();}
      out.computeIfAbsent(app,k->new ArrayList<>()).add(i);
    }
    return out;
  }

  String label(AppWidgetProviderInfo i){try{return i.loadLabel(a.getPackageManager());}catch(Exception e){return i.provider.getShortClassName();}}
  Drawable preview(AppWidgetProviderInfo i){
    try{Drawable d=i.loadPreviewImage(a,a.getResources().getDisplayMetrics().densityDpi);if(d!=null)return d;}catch(Exception ignored){}
    try{return i.loadIcon(a,a.getResources().getDisplayMetrics().densityDpi);}catch(Exception e){return null;}
  }

  void add(AppWidgetProviderInfo info){
    int id=host.allocateAppWidgetId();pendingId=id;pendingInfo=info;
    Bundle opts=sizeOptions();
    boolean bound=false;
    try{bound=mgr.bindAppWidgetIdIfAllowed(id,info.getProfile(),info.provider,opts);}catch(Exception ignored){}
    if(bound){configure(id,info);return;}
    // The system asks the user once whether Glint may create widgets.
    Intent bind=new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
      .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
      .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,info.provider)
      .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE,info.getProfile())
      .putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS,opts);
    try{a.startActivityForResult(bind,REQ_BIND);}catch(Exception e){cancel();}
  }

  void configure(int id,AppWidgetProviderInfo info){
    if(info.configure!=null&&(info.widgetFeatures&AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL)==0){
      try{host.startAppWidgetConfigureActivityForResult(a,id,0,REQ_CONFIG,null);return;}catch(Exception e){/* fall through */}
    }
    finish(id);
  }

  /** Returns true if the result belonged to the widget flow. */
  boolean onResult(int request,int result){
    if(request!=REQ_BIND&&request!=REQ_CONFIG)return false;
    if(pendingId<0)return true;
    if(result!=Activity.RESULT_OK){cancel();return true;}
    if(request==REQ_BIND)configure(pendingId,pendingInfo);else finish(pendingId);
    return true;
  }
  void cancel(){if(pendingId>=0)try{host.deleteAppWidgetId(pendingId);}catch(Exception ignored){}pendingId=-1;pendingInfo=null;}
  void finish(int id){
    ArrayList<String> p=pages();p.add("aw:"+id);save(p);pendingId=-1;pendingInfo=null;
    prefs.edit().putString("stack_focus","aw:"+id).apply();
    done.changed();
  }

  /** Widgets are told the stack's real size so they lay out for it. */
  Bundle sizeOptions(){
    // The page the stack sits on: the window on a phone, one page of the spread on wide windows.
    float density=a.getResources().getDisplayMetrics().density;
    HomePager pager=a instanceof HomeActivity?((HomeActivity)a).pager:null;
    int page=pager!=null&&pager.slotWidth()>0?pager.slotWidth():a.getWindowManager().getCurrentWindowMetrics().getBounds().width();
    float w=page/density-40,h=178;
    Bundle b=new Bundle();
    b.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,Math.round(w));b.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,Math.round(w));
    b.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,Math.round(h));b.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,Math.round(h));
    b.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,new ArrayList<>(Collections.singletonList(new SizeF(w,h))));
    // One UI's own host passes these; Samsung widgets (Weather, Battery, Clock) style themselves from them.
    b.putFloat("semShapeRadius",26f);b.putInt("darkModeStatus",32);b.putFloat("semDisplayDensity",a.getResources().getDisplayMetrics().density);b.putBoolean("semIsWallpaperBlurSupported",false);b.putInt("semWidgetStyle",1);
    return b;
  }

  View view(String page){
    int id=id(page);AppWidgetProviderInfo info=mgr.getAppWidgetInfo(id);
    if(info==null)return null;
    AppWidgetHostView v=host.createView(a.getApplicationContext(),id,info);
    try{mgr.updateAppWidgetOptions(id,sizeOptions());}catch(Exception ignored){}
    v.setPadding(0,0,0,0);
    return v;
  }
  String name(String page){
    if(!page.startsWith("aw:"))return title(page);
    AppWidgetProviderInfo info=mgr.getAppWidgetInfo(id(page));
    if(info==null)return "Widget";
    try{PackageManager pm=a.getPackageManager();return pm.getApplicationLabel(pm.getApplicationInfo(info.provider.getPackageName(),0))+" · "+label(info);}catch(Exception e){return label(info);}
  }

  static final class TextUtils{static String join(String d,List<String> l){StringBuilder b=new StringBuilder();for(String s:l){if(b.length()>0)b.append(d);b.append(s);}return b.toString();}}
}
