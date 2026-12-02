package dev.glint.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.DownloadManager;
import android.app.SearchManager;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.util.*;

/**
 * Safari: a web browser shaped after iPhone Safari (iOS 26) on Android's WebView. One activity holds the tabs, the
 * page, the floating bottom address bar, the start page, the tab overview and the sheets.
 *
 * Launch with {@code new Intent(ctx, SafariActivity.class)}; optional extra {@link #EXTRA_URL} (an address or search
 * words). As the default browser it also receives ACTION_VIEW http/https and web searches, each in a new tab.
 * Private Browsing runs in {@link SafariPrivateActivity}, a separate process with its own WebView data directory.
 */
public class SafariActivity extends Activity implements SafariViews.SheetHost {
  static final String EXTRA_URL="url",EXTRA_OVERVIEW="overview",EXTRA_NEW_TAB="new_tab";
  static final int REQ_FILE=51,REQ_LOCATION=52,REQ_MEDIA=53,REQ_ROLE=54,REQ_IMPORT=55;
  SafariReader reader;
  static final int[] ZOOMS={50,75,85,100,115,125,150,175,200,250,300};

  boolean privateMode;SafariStore store;float d;int nightMode;final Handler h=new Handler(Looper.getMainLooper());
  FrameLayout root,stage,overlay,hudLayer,pageSlot;PageFrame holder;View statusStrip,dimUnder,errorView;SafariViews.Snap under,neighbor;
  SafariBar bar;SafariStart startPage,panel;SafariOverview overview;SafariViews.Sheet sheet;
  final ArrayList<SafariTab> tabs=new ArrayList<>();int activeIndex=-1;
  int insetTop,insetBottom,ime;boolean imeAnimating,recreating,forwarding;

  /** Tabs carried across a light/dark switch (the activity is recreated so pages see the new colour scheme). */
  static final class Carry{boolean privateMode;ArrayList<SafariTab> tabs;int active;}
  static Carry carry;

  boolean isPrivate(){return false;}
  /** The Work profile's activity says so; Personal is the plain one. */
  boolean isWork(){return false;}

  // ===============================================================================================================
  @Override protected void onCreate(Bundle state){
    privateMode=isPrivate();
    nightMode=getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK;boolean dark=nightMode==Configuration.UI_MODE_NIGHT_YES;
    // The WebView reports prefers-color-scheme from the activity theme, so the theme follows the system.
    setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
    super.onCreate(state);StudioMotion.activity(this);
    SafariViews.P=new SafariViews.Pal(dark||privateMode,privateMode);
    d=getResources().getDisplayMetrics().density;store=SafariStore.get(this);store.privateMode=privateMode;
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    w.setBackgroundDrawable(new ColorDrawable(SafariViews.P.bg));w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    if(privateMode&&Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
    build();
    restoreTabs();
    handleIntent(getIntent(),true);
    updateBack();
  }

  void build(){
    SafariViews.Pal P=SafariViews.P;
    root=new FrameLayout(this);root.setBackgroundColor(0xFF000000);
    stage=new FrameLayout(this);stage.setBackgroundColor(P.bg);
    stage.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),stageRadius);}});
    root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
    holder=new PageFrame(this);holder.setBackgroundColor(P.bg);holder.setClipChildren(true);
    under=new SafariViews.Snap(this);under.setVisibility(View.GONE);holder.addView(under,new FrameLayout.LayoutParams(-1,-1));
    dimUnder=new View(this);dimUnder.setBackgroundColor(0xFF000000);dimUnder.setVisibility(View.GONE);holder.addView(dimUnder,new FrameLayout.LayoutParams(-1,-1));
    pageSlot=new FrameLayout(this);pageSlot.setBackgroundColor(P.bg);holder.addView(pageSlot,new FrameLayout.LayoutParams(-1,-1));
    neighbor=new SafariViews.Snap(this);neighbor.setVisibility(View.GONE);holder.addView(neighbor,new FrameLayout.LayoutParams(-1,-1));
    stage.addView(holder,new FrameLayout.LayoutParams(-1,-1));
    statusStrip=new View(this);statusStrip.setBackgroundColor(P.bg);statusStrip.setOnClickListener(v->scrollToTop());statusStrip.setContentDescription("Scroll to top");
    stage.addView(statusStrip,new FrameLayout.LayoutParams(-1,0,Gravity.TOP));
    panel=new SafariStart(this,true);panel.setVisibility(View.GONE);stage.addView(panel,new FrameLayout.LayoutParams(-1,-1));
    bar=new SafariBar(this);stage.addView(bar,new FrameLayout.LayoutParams(-1,Glint.dp(this,118),Gravity.BOTTOM));
    startPage=new SafariStart(this,false);
    overview=new SafariOverview(this);root.addView(overview,new FrameLayout.LayoutParams(-1,-1));
    overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    overlay.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){public void onChildViewAdded(View p,View c){updateBack();}public void onChildViewRemoved(View p,View c){h.post(SafariActivity.this::updateBack);}});
    // Confirmation capsules float above everything without counting as something Back should dismiss.
    hudLayer=new FrameLayout(this);root.addView(hudLayer,new FrameLayout.LayoutParams(-1,-1));
    setContentView(root);
    backS=new Spring(holder,0,this::applyBack,0.0008f);
    swipeS=new Spring(holder,0,this::applySwipe,0.4f);

    root.setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      applyInsets(s.top,s.bottom);if(!imeAnimating)setIme(in.getInsets(WindowInsets.Type.ime()).bottom);return WindowInsets.CONSUMED;});
    // The address field rides the keyboard frame by frame.
    root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP){
      @Override public void onPrepare(WindowInsetsAnimation an){if((an.getTypeMask()&WindowInsets.Type.ime())!=0)imeAnimating=true;}
      @Override public WindowInsets onProgress(WindowInsets in,List<WindowInsetsAnimation> list){setIme(in.getInsets(WindowInsets.Type.ime()).bottom);return in;}
      @Override public void onEnd(WindowInsetsAnimation an){if((an.getTypeMask()&WindowInsets.Type.ime())!=0){imeAnimating=false;WindowInsets ri=root.getRootWindowInsets();if(ri!=null)setIme(ri.getInsets(WindowInsets.Type.ime()).bottom);}}
    });
    systemBarIcons(P.bg);
  }

  void applyInsets(int top,int bottom){
    if(top==insetTop&&bottom==insetBottom&&statusStrip.getLayoutParams().height==top)return;insetTop=top;insetBottom=bottom;
    bar.insets(bottom);
    FrameLayout.LayoutParams hl=(FrameLayout.LayoutParams)holder.getLayoutParams();hl.topMargin=top;if(ime==0)hl.bottomMargin=bar.collapsedHeight();holder.setLayoutParams(hl);
    statusStrip.getLayoutParams().height=top;statusStrip.setLayoutParams(statusStrip.getLayoutParams());
    startPage.pad(Glint.dp(this,4),Glint.dp(this,96));panel.pad(top+Glint.dp(this,4),Glint.dp(this,100)+bottom);
    overview.insets(top,bottom);
    if(sheet!=null)sheet.insets();
  }
  /**
   * Keyboard: the address and find fields ride on top of it; while typing into a web page the bar steps aside and
   * the page area shrinks to end at the keyboard, so the focused field scrolls into view.
   */
  void setIme(int im){
    ime=im;float off=Math.max(0,im-insetBottom);SafariTab t=active();
    boolean webTyping=off>0&&bar.mode==SafariBar.BROWSE&&t!=null&&t.web!=null&&t.web.hasFocus();
    if(webTyping){bar.setIme(0);float hide=Math.min(1,off/dp(60));bar.setAlpha(1-hide);bar.setVisibility(hide>0.98f?View.INVISIBLE:View.VISIBLE);}
    else{bar.setAlpha(1);bar.setVisibility(View.VISIBLE);bar.setIme(off);}
    if(!imeAnimating){int bottom=webTyping?im:bar.mode==SafariBar.FIND&&off>0?im+dp(70):bar.collapsedHeight();
      FrameLayout.LayoutParams hl=(FrameLayout.LayoutParams)holder.getLayoutParams();if(hl.bottomMargin!=bottom){hl.bottomMargin=bottom;holder.setLayoutParams(hl);}}
    panel.pad(insetTop+Glint.dp(this,4),Glint.dp(this,100)+insetBottom+(int)off);
  }

  int dp(float v){return Math.round(v*d);}
  SafariTab active(){return activeIndex>=0&&activeIndex<tabs.size()?tabs.get(activeIndex):null;}
  boolean hasPage(){SafariTab t=active();return t!=null&&!t.blank()&&t.web!=null;}
  int chromeColor(){return SafariViews.P.chrome;}

  // ===============================================================================================================
  // Lifecycle
  @Override protected void onNewIntent(Intent i){super.onNewIntent(i);handleIntent(i,false);}
  @Override protected void onResume(){
    super.onResume();SafariTab t=active();if(t!=null&&t.web!=null)t.web.onResume();
    store.refreshIfChanged();if(overview.showing)overview.updateChrome();
    if(!forwarding)store.setLastPrivate(privateMode);forwarding=false;
  }
  @Override protected void onPause(){
    SafariTab t=active();if(t!=null&&clean())snapshotPage(t);
    if(t!=null&&t.web!=null)t.web.onPause();
    CookieManager.getInstance().flush();saveTabsNow();
    super.onPause();
  }
  @Override protected void onDestroy(){
    h.removeCallbacksAndMessages(null);
    if(isChangingConfigurations()&&!recreating)carryTabs();
    for(SafariTab t:tabs)if(t.web!=null){try{t.web.destroy();}catch(Exception ignored){}t.web=null;}
    if(privateMode&&isFinishing()&&!isChangingConfigurations()){wipePrivate();h.postDelayed(()->android.os.Process.killProcess(android.os.Process.myPid()),300);}
    super.onDestroy();
  }
  @Override public void onConfigurationChanged(Configuration c){
    super.onConfigurationChanged(c);int night=c.uiMode&Configuration.UI_MODE_NIGHT_MASK;
    if(night!=nightMode){nightMode=night;carryTabs();recreating=true;recreate();return;}
    if(overview.showing)overview.layoutCells(false);
  }
  void carryTabs(){
    Carry cy=new Carry();cy.privateMode=privateMode;cy.active=activeIndex;
    for(SafariTab t:tabs){if(t.web!=null){Bundle b=new Bundle();try{t.web.saveState(b);t.state=b;}catch(Exception ignored){}pageSlot.removeView(t.web);try{t.web.destroy();}catch(Exception ignored){}t.web=null;}}
    cy.tabs=new ArrayList<>(tabs);carry=cy;
  }
  @Override public void onTrimMemory(int level){
    super.onTrimMemory(level);
    if(level>=TRIM_MEMORY_RUNNING_LOW){SafariTab a=active();for(SafariTab t:tabs)if(t!=a)sleep(t);}
    if(level>=TRIM_MEMORY_RUNNING_CRITICAL){SafariTab a=active();for(SafariTab t:tabs)if(t!=a){t.shot=null;t.forgetPages();}}
  }

  void restoreTabs(){
    Carry c=carry;carry=null;
    if(c!=null&&c.privateMode==privateMode){tabs.addAll(c.tabs);activeIndex=c.active;}
    else if(!privateMode){for(SafariStore.SavedTab s:store.loadTabs())tabs.add(new SafariTab(s.id,s.url,s.title));activeIndex=store.activeTab();}
    if(tabs.isEmpty()){if(!privateMode)tabs.add(new SafariTab(null,null));}
    activeIndex=tabs.isEmpty()?-1:Math.max(0,Math.min(tabs.size()-1,activeIndex));
    if(active()!=null)activate(active());
  }

  void handleIntent(Intent i,boolean created){
    if(i==null)return;
    String action=i.getAction();Uri data=i.getData();String url=null;boolean external=false;
    if(Intent.ACTION_VIEW.equals(action)&&data!=null){String s=data.getScheme();if("http".equalsIgnoreCase(s)||"https".equalsIgnoreCase(s)){url=SafariStore.upgrade(data.toString());external=true;}}
    else if(Intent.ACTION_WEB_SEARCH.equals(action)||Intent.ACTION_SEARCH.equals(action)){String q=i.getStringExtra(SearchManager.QUERY);if(q!=null&&!q.trim().isEmpty()){url=store.resolve(q);external=true;}}
    String extra=null;try{extra=i.getStringExtra(EXTRA_URL);}catch(Exception ignored){}
    if(url==null&&extra!=null){String r=store.resolve(extra);if(SafariStore.web(r))url=r;}
    boolean wantOverview=i.getBooleanExtra(EXTRA_OVERVIEW,false),wantNew=i.getBooleanExtra(EXTRA_NEW_TAB,false);
    setIntent(new Intent(this,getClass()));
    if(url!=null){
      if(overview.showing)overview.hide();if(bar.mode!=SafariBar.BROWSE){endEdit(true);endFind();}
      closeOverlays();newTab(url,external);return;
    }
    if(wantNew){if(overview.showing)overview.hide();newTab(null,false);root.post(()->beginEdit(null));return;}
    if(wantOverview){if(overview.showing)overview.updateChrome();else root.post(()->openOverview(!created));return;}
    if(tabs.isEmpty())newTab(null,false);
    // Back from Home while Private Browsing is still open: go straight back to it, as Safari does.
    if(!privateMode&&(action==null||Intent.ACTION_MAIN.equals(action))&&store.lastPrivate()&&privateAlive()){
      forwarding=true;startActivity(new Intent(this,SafariPrivateActivity.class),ActivityOptions.makeCustomAnimation(this,0,0).toBundle());
    }
  }
  boolean privateAlive(){
    try{ActivityManager am=getSystemService(ActivityManager.class);for(ActivityManager.RunningAppProcessInfo p:am.getRunningAppProcesses())if(p.processName!=null&&p.processName.endsWith(":safari_private"))return true;}catch(Exception ignored){}
    return false;
  }

  // ===============================================================================================================
  // Tabs
  SafariWeb ensureWeb(SafariTab t){
    if(t.web!=null)return t.web;t.web=new SafariWeb(this,t);
    boolean restored=false;
    if(t.state!=null){try{WebBackForwardList l=t.web.restoreState(t.state);restored=l!=null&&l.getSize()>0;}catch(Exception ignored){}t.state=null;}
    if(!restored&&t.url!=null&&!t.url.isEmpty()&&!"about:blank".equals(t.url))t.web.loadUrl(t.url);
    return t.web;
  }
  void activate(SafariTab t){
    if(t==null)return;SafariTab old=active();
    if(old!=null&&old!=t&&old.web!=null)old.web.onPause();
    activeIndex=tabs.indexOf(t);t.used=System.currentTimeMillis();
    pageSlot.removeAllViews();hideError();
    if(t.blank()){pageSlot.addView(startPage,new FrameLayout.LayoutParams(-1,-1));startPage.query("");}
    else{SafariWeb w=ensureWeb(t);if(w.getParent()!=null)((ViewGroup)w.getParent()).removeView(w);pageSlot.addView(w,new FrameLayout.LayoutParams(-1,-1));w.onResume();w.setTranslationY(0);if(t.error!=null)showError(t);}
    bar.showPage(t.url,t.title,t.loading);bar.progressState(t.loading,t.progress);
    updateNav();updateStatusColor();bar.expand(true);updateBack();saveTabsSoon();trimWarm();
  }
  /** Keeps a few recently used tabs' pages alive; the rest sleep with their back/forward list saved. */
  void trimWarm(){
    ArrayList<SafariTab> live=new ArrayList<>();for(SafariTab t:tabs)if(t.web!=null)live.add(t);
    Collections.sort(live,(x,y)->Long.compare(y.used,x.used));SafariTab a=active();
    for(int i=0;i<live.size();i++)if(i>=4&&live.get(i)!=a)sleep(live.get(i));
    ArrayList<SafariTab> byUse=new ArrayList<>(tabs);Collections.sort(byUse,(x,y)->Long.compare(y.used,x.used));
    for(int i=0;i<byUse.size();i++){SafariTab t=byUse.get(i);if(i>=16)t.shot=null;if(i>=3&&t!=a)t.forgetPages();}
  }
  void sleep(SafariTab t){
    if(t.web==null)return;Bundle b=new Bundle();try{t.web.saveState(b);t.state=b;}catch(Exception ignored){}
    if(t.web.getParent()!=null)((ViewGroup)t.web.getParent()).removeView(t.web);try{t.web.destroy();}catch(Exception ignored){}t.web=null;t.forgetPages();
  }
  SafariTab newTab(String url,boolean external){
    SafariTab cur=active();if(cur!=null&&clean())snapshotPage(cur);
    SafariTab t=new SafariTab(url,null);t.external=external;tabs.add(t);activate(t);
    if(StudioMotion.enabled(this)){pageSlot.setTranslationY(dp(36));pageSlot.setAlpha(0.4f);Spring.to(pageSlot,Spring.Y,0,new float[]{0.42f,0.9f});Spring.to(pageSlot,Spring.ALPHA,1,Spring.SNAPPY);}
    return t;
  }
  void openInNewTab(String url,boolean background){
    if(url==null)return;String u=SafariStore.upgrade(url);
    if(background){SafariTab t=new SafariTab(u,null);int at=activeIndex+1;tabs.add(Math.min(at,tabs.size()),t);if(at<=activeIndex)activeIndex++;saveTabsSoon();hud("Opened in Background","tabs");Haptics.confirm(holder);return;}
    newTab(u,false);
  }
  void closeTab(SafariTab t,boolean fromOverview){
    int i=tabs.indexOf(t);if(i<0)return;boolean wasActive=t==active();
    tabs.remove(i);if(t.web!=null){if(t.web.getParent()!=null)((ViewGroup)t.web.getParent()).removeView(t.web);try{t.web.destroy();}catch(Exception ignored){}t.web=null;}
    t.shot=null;t.forgetPages();
    if(overview.showing)overview.removeTab(t);
    if(tabs.isEmpty()){
      activeIndex=-1;pageSlot.removeAllViews();
      if(privateMode)wipePrivate();
      if(!overview.showing)newTab(null,false);
    }else if(wasActive){activeIndex=Math.min(i,tabs.size()-1);if(t.opener!=null&&tabs.contains(t.opener))activeIndex=tabs.indexOf(t.opener);if(!overview.showing)activate(tabs.get(activeIndex));else{pageSlot.removeAllViews();overview.updateChrome();}}
    else if(i<activeIndex)activeIndex--;
    if(overview.showing)overview.updateChrome();
    saveTabsSoon();updateBack();
  }
  void closeOtherTabs(SafariTab keep){for(SafariTab t:new ArrayList<>(tabs))if(t!=keep)closeTab(t,true);}
  final Runnable saveTabsRun=this::saveTabsNow;
  void saveTabsSoon(){h.removeCallbacks(saveTabsRun);h.postDelayed(saveTabsRun,600);}
  void saveTabsNow(){h.removeCallbacks(saveTabsRun);if(!privateMode)store.saveTabs(tabs,Math.max(0,activeIndex));}

  // ===============================================================================================================
  // Page events from SafariWeb
  void pageStarted(SafariTab t,String url){
    t.url=url;t.loading=true;t.error=null;t.progress=10;if(t.web!=null)t.web.getSettings().setTextZoom(store.zoom(url));
    if(t==active()){hideError();bar.showPage(url,t.title,true);bar.setProgress(Math.max(10,t.progress));updateNav();if(bar.mode==SafariBar.BROWSE)bar.expand(true);}
  }
  void pageFinished(SafariTab t,String url){
    t.loading=false;t.progress=100;if(t==active()){bar.setProgress(100);updateNav();}
    readThemeColor(t);store.title(url,t.title);saveTabsSoon();applyHidden(t,url);
    h.postDelayed(()->{if(t==active()&&clean())snapshotPage(t);},700);
  }
  void pageVisible(SafariTab t,String url){applyHidden(t,url);if(t==active()&&backRevealPending)revealBack();}
  void visited(SafariTab t,String url,boolean reload){
    if(url==null)return;t.url=url;if(!reload)store.visit(url,t.title);
    if(t==active()){bar.showPage(url,t.title,t.loading);updateNav();updateBack();if(backRevealPending){h.removeCallbacks(revealBackRun);h.postDelayed(revealBackRun,90);}}
    saveTabsSoon();
  }
  void progress(SafariTab t,int p){t.progress=p;if(t==active())bar.setProgress(p);}
  void titled(SafariTab t,String title){t.title=title;store.title(t.url,title);saveTabsSoon();}
  void iconed(SafariTab t,Bitmap icon){store.putIcon(t.url,icon);}
  void webTouched(SafariTab t){}
  int scrollDownAcc,scrollUpAcc;
  final Runnable idleShot=()->{SafariTab t=active();if(t!=null&&clean())snapshotPage(t);};
  void webScrolled(SafariTab t,int y,int dy,boolean touching){
    if(t!=active()||bar.mode!=SafariBar.BROWSE||swiping)return;
    if(dy>0){scrollUpAcc=0;scrollDownAcc+=dy;if(y>dp(40)&&scrollDownAcc>dp(16))bar.expand(false);}
    else if(dy<0){scrollDownAcc=0;scrollUpAcc-=dy;if(scrollUpAcc>dp(48)||y<=dp(4))bar.expand(true);}
    h.removeCallbacks(idleShot);h.postDelayed(idleShot,650);
  }
  void barMoved(){}
  boolean navigating(SafariTab t,String url,boolean mainFrame,boolean gesture){if(mainFrame&&t==active()&&clean())snapshotPage(t);return false;}

  void updateNav(){SafariTab t=active();bar.setNav(t!=null&&t.web!=null&&t.web.canGoBack(),t!=null&&t.web!=null&&t.web.canGoForward());}
  void scrollToTop(){SafariTab t=active();if(t!=null&&t.web!=null&&!t.blank()){t.web.pageUp(true);bar.expand(true);}else startPage.scroll.smoothScrollTo(0,0);}

  /** The page's theme-color (or its background) tints the strip under the status bar. */
  void readThemeColor(SafariTab t){
    if(t.web==null)return;
    String js="(function(){var ms=document.querySelectorAll('meta[name=\"theme-color\"]');for(var i=0;i<ms.length;i++){var md=ms[i].getAttribute('media');if(!md||matchMedia(md).matches)return ms[i].content;}"
      +"var b=getComputedStyle(document.body||document.documentElement).backgroundColor;if(!b||b.indexOf('rgba(0, 0, 0, 0)')==0)b=getComputedStyle(document.documentElement).backgroundColor;return b||'';})()";
    try{t.web.evaluateJavascript(js,v->{t.themeColor=parseCss(v);if(t==active())updateStatusColor();});}catch(Exception ignored){}
  }
  static int parseCss(String v){
    if(v==null)return 0;v=v.trim();if(v.startsWith("\"")&&v.endsWith("\"")&&v.length()>=2)v=v.substring(1,v.length()-1);v=v.trim().toLowerCase(Locale.ROOT);
    try{
      if(v.startsWith("#")){String hx=v.substring(1);if(hx.length()==3)hx=""+hx.charAt(0)+hx.charAt(0)+hx.charAt(1)+hx.charAt(1)+hx.charAt(2)+hx.charAt(2);if(hx.length()==8)hx=hx.substring(0,6);if(hx.length()!=6)return 0;return 0xFF000000|Integer.parseInt(hx,16);}
      if(v.startsWith("rgb")){String[] p=v.substring(v.indexOf('(')+1,v.indexOf(')')).split("[,/\\s]+");int r=Math.round(Float.parseFloat(p[0])),g=Math.round(Float.parseFloat(p[1])),b=Math.round(Float.parseFloat(p[2]));
        if(p.length>3){float al=Float.parseFloat(p[3].replace("%",""));if(p[3].endsWith("%"))al/=100f;if(al<0.6f)return 0;}return Color.rgb(r,g,b);}
    }catch(Exception ignored){}
    return 0;
  }
  void updateStatusColor(){SafariTab t=active();int c=t==null||t.blank()?SafariViews.P.grouped:t.themeColor!=0?t.themeColor:SafariViews.P.bg;
    if(privateMode&&(t==null||t.blank()))c=SafariViews.P.grouped;statusStrip.setBackgroundColor(c);systemBarIcons(c);}
  void systemBarIcons(int top){
    WindowInsetsController wc=getWindow().getInsetsController();if(wc==null)return;
    boolean lightTop=Color.luminance(top|0xFF000000)>0.5f&&stage.getScaleX()>0.999f;boolean lightBottom=!SafariViews.P.dark;
    wc.setSystemBarsAppearance((lightTop?WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS:0)|(lightBottom?WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS:0),WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
  }

  // Errors -------------------------------------------------------------------------------------------------------
  void pageError(SafariTab t,String url,int code,String desc){
    String dsc=desc==null?"":desc;if(dsc.contains("ERR_ABORTED")||code==WebViewClient.ERROR_UNSAFE_RESOURCE)return;
    boolean show=code==WebViewClient.ERROR_HOST_LOOKUP||code==WebViewClient.ERROR_CONNECT||code==WebViewClient.ERROR_TIMEOUT||code==WebViewClient.ERROR_FAILED_SSL_HANDSHAKE||code==-11||code==WebViewClient.ERROR_BAD_URL||code==WebViewClient.ERROR_REDIRECT_LOOP||code==WebViewClient.ERROR_IO||code==WebViewClient.ERROR_TOO_MANY_REQUESTS||code==WebViewClient.ERROR_UNSUPPORTED_SCHEME
      ||dsc.contains("CLEARTEXT")||dsc.contains("INTERNET_DISCONNECTED")||dsc.contains("NAME_NOT_RESOLVED")||dsc.contains("CONNECTION_REFUSED")||dsc.contains("ADDRESS_UNREACHABLE")||dsc.contains("CONNECTION_TIMED_OUT")||dsc.contains("SSL")||dsc.contains("CERT");
    if(!show)return;
    String host=SafariStore.displayHost(url);boolean offline=false;try{offline=getSystemService(ConnectivityManager.class).getActiveNetwork()==null;}catch(Exception ignored){}
    String msg;
    if("ssl".equals(desc)||dsc.contains("CERT")||dsc.contains("SSL"))msg="ssl";
    else if(dsc.contains("CLEARTEXT"))msg="This website doesn't offer a secure (HTTPS) connection, and Glint Browser only opens secure pages.";
    else if(offline||dsc.contains("INTERNET_DISCONNECTED"))msg="Glint Browser can't open the page because your phone isn't connected to the internet.";
    else if(code==WebViewClient.ERROR_HOST_LOOKUP||dsc.contains("NAME_NOT_RESOLVED"))msg="Glint Browser can't open the page because the server for “"+host+"” can't be found.";
    else if(code==WebViewClient.ERROR_TIMEOUT||dsc.contains("TIMED_OUT"))msg="Glint Browser can't open the page because the server stopped responding.";
    else if(code==WebViewClient.ERROR_REDIRECT_LOOP)msg="Glint Browser can't open the page because too many redirects occurred.";
    else msg="Glint Browser can't open the page because it couldn't connect to the server.";
    t.error=msg;t.errorUrl=url;t.loading=false;if(t==active()){showError(t);bar.setProgress(100);}
  }
  void showError(SafariTab t){
    hideError();boolean ssl="ssl".equals(t.error);SafariViews.Pal P=SafariViews.P;
    LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);c.setGravity(Gravity.CENTER);c.setBackgroundColor(P.grouped);c.setPadding(dp(36),0,dp(36),dp(80));c.setClickable(true);
    ImageView g=new ImageView(this);g.setImageDrawable(SafariViews.icon(ssl?"warning":"globe",P.label3).weight(1.4f));c.addView(g,new LinearLayout.LayoutParams(dp(64),dp(64)));
    TextView ti=SafariViews.text(this,ssl?"This Connection Is Not Private":"Glint Browser Can't Open the Page",22,700,P.label);ti.setGravity(Gravity.CENTER);ti.setPadding(0,dp(16),0,dp(10));c.addView(ti);
    TextView m=SafariViews.text(this,ssl?"This website may be impersonating “"+SafariStore.displayHost(t.errorUrl)+"” to steal personal or financial information. Glint Browser didn't open it.":t.error,15,430,P.label2);m.setGravity(Gravity.CENTER);m.setLineSpacing(0,1.18f);c.addView(m);
    TextView b=SafariViews.text(this,ssl?"Go Back":"Try Again",17,560,P.blue);b.setGravity(Gravity.CENTER);b.setPadding(dp(18),dp(12),dp(18),dp(12));SafariViews.pressFade(b);
    b.setOnClickListener(v->{if(ssl&&t.web!=null&&t.web.canGoBack()){t.error=null;hideError();t.web.goBack();}else{t.error=null;hideError();if(t.web!=null){if(t.errorUrl!=null)t.web.loadUrl(t.errorUrl);else t.web.reload();}}});
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-2,-2);bl.topMargin=dp(14);c.addView(b,bl);
    errorView=c;pageSlot.addView(c,new FrameLayout.LayoutParams(-1,-1));
    if(StudioMotion.enabled(this)){c.setAlpha(0);Spring.to(c,Spring.ALPHA,1,Spring.SNAPPY);}
  }
  void hideError(){if(errorView!=null){pageSlot.removeView(errorView);errorView=null;}}

  void rendererGone(SafariTab t,SafariWeb w){
    if(w.getParent()!=null)((ViewGroup)w.getParent()).removeView(w);try{w.destroy();}catch(Exception ignored){}
    if(t.web==w)t.web=null;t.state=null;t.loading=false;
    if(t==active()){activate(t);hud("This webpage was reloaded because a problem occurred.",null);}
  }

  // ===============================================================================================================
  // Snapshots (GPU readback of what is on screen)
  boolean clean(){return overlay.getChildCount()==0&&!overview.showing&&bar.mode==SafariBar.BROWSE&&!swiping&&backKind==B_NONE&&!backRevealPending&&fsView==null&&stage.getScaleX()>0.999f&&panel.getVisibility()!=View.VISIBLE&&holder.getWidth()>0&&pageSlot.getTranslationX()==0;}
  void capture(java.util.function.Consumer<Bitmap> done){
    int w=holder.getWidth(),hh=holder.getHeight();if(w<=0||hh<=0||!holder.isAttachedToWindow()){done.accept(null);return;}
    int bw=Math.min(w,540),bh=Math.max(1,Math.round(hh*(bw/(float)w)));
    Bitmap b;try{b=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);}catch(OutOfMemoryError e){done.accept(null);return;}
    int[] loc=new int[2];holder.getLocationInWindow(loc);Rect src=new Rect(loc[0],loc[1],loc[0]+w,loc[1]+hh);
    try{PixelCopy.request(getWindow(),src,b,r->done.accept(r==PixelCopy.SUCCESS?b:null),h);}catch(Exception e){done.accept(null);}
  }
  void snapshotPage(SafariTab t){
    if(t==null||t!=active())return;int index=-1;String url=t.url;
    if(t.web!=null){try{WebBackForwardList l=t.web.copyBackForwardList();index=l.getCurrentIndex();if(l.getCurrentItem()!=null)url=l.getCurrentItem().getUrl();}catch(Exception ignored){}}
    final int idx=index;final String u=url;
    capture(b->{if(b==null)return;t.shot=b;if(idx>=0&&u!=null)t.keepPage(idx,u,b);});
  }

  // ===============================================================================================================
  // Back: system back (predictive, interactive on Android 14+), the in-app edge swipe, and onBackPressed all land here.
  static final int B_NONE=0,B_NAV=1,B_DISMISS=2,B_FULLSCREEN=3,B_OVERVIEW=4,B_EDIT=5,B_EXTERNAL=6;
  int backKind=B_NONE;float backDir=1,backStartX;Spring backS;boolean backRevealPending,backRegistered;Object backCb;
  int decideBack(){
    if(fsView!=null)return B_FULLSCREEN;
    if(overlay.getChildCount()>0)return B_DISMISS;
    if(overview!=null&&overview.showing)return B_OVERVIEW;
    if(bar!=null&&bar.mode!=SafariBar.BROWSE)return B_EDIT;
    SafariTab t=active();if(t!=null&&t.web!=null&&t.web.canGoBack())return B_NAV;
    if(t!=null&&t.external)return B_EXTERNAL;
    return B_NONE;
  }
  void updateBack(){
    // Always handled here: with nothing to go back to, Safari steps into the background (its tabs stay open)
    // instead of being finished, which is what the system would do to a non-launcher activity.
    if(Build.VERSION.SDK_INT<33||bar==null)return;boolean need=true;
    if(need==backRegistered)return;
    try{
      android.window.OnBackInvokedDispatcher disp=getOnBackInvokedDispatcher();
      if(backCb==null)backCb=Build.VERSION.SDK_INT>=34?new BackAnimation():(android.window.OnBackInvokedCallback)this::backInvoked;
      if(need)disp.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,(android.window.OnBackInvokedCallback)backCb);
      else disp.unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCb);
      backRegistered=need;
    }catch(Exception ignored){}
  }
  final class BackAnimation implements android.window.OnBackAnimationCallback {
    @Override public void onBackStarted(android.window.BackEvent e){backStart(e.getSwipeEdge()==android.window.BackEvent.EDGE_RIGHT?-1:1,e.getTouchX());}
    @Override public void onBackProgressed(android.window.BackEvent e){backMove(e.getTouchX());}
    @Override public void onBackInvoked(){backInvoked();}
    @Override public void onBackCancelled(){backCancel();}
  }
  void backStart(int dir,float x){
    if(backKind==B_NAV||backRevealPending)return;int k=decideBack();if(k!=B_NAV){backKind=B_NONE;return;}
    SafariTab t=active();Bitmap b=null;
    try{WebBackForwardList l=t.web.copyBackForwardList();int idx=l.getCurrentIndex()-1;if(idx>=0)b=t.page(idx,l.getItemAtIndex(idx).getUrl());}catch(Exception ignored){}
    backKind=B_NAV;backDir=dir;backStartX=x;
    under.set(b,SafariViews.P.bg);under.setAlpha(1);under.setVisibility(View.VISIBLE);dimUnder.setVisibility(View.VISIBLE);pageSlot.setElevation(dp(12));
    if(bar.mode==SafariBar.BROWSE)bar.expand(true);
    backS.snapQuiet(0);applyBack(0);
  }
  void applyBack(float t){float W=holder.getWidth();pageSlot.setTranslationX(backDir*W*t);under.setTranslationX(-backDir*W*0.3f*(1-t));dimUnder.setAlpha(0.2f*(1-Math.max(0,Math.min(1,t))));}
  void backMove(float x){if(backKind!=B_NAV)return;float W=Math.max(1,holder.getWidth());backS.snapQuiet(Math.max(0,Math.min(1,backDir*(x-backStartX)/W)));}
  void backCommit(float velocity){
    if(backKind!=B_NAV)return;SafariTab t=active();Haptics.tick(holder);
    backS.tune(new float[]{0.34f,1f}).fling(1,velocity,()->{
      backKind=B_NONE;if(t!=null&&t.web!=null&&t.web.canGoBack()){t.web.goBack();backRevealPending=true;h.removeCallbacks(revealBackRun);h.postDelayed(revealBackRun,650);}else revealBack();updateBack();});
  }
  void backCancel(){if(backKind!=B_NAV)return;backKind=B_NONE;backS.tune(new float[]{0.3f,1f}).to(0,()->{if(backKind==B_NONE&&!backRevealPending){under.setVisibility(View.GONE);dimUnder.setVisibility(View.GONE);pageSlot.setElevation(0);pageSlot.setTranslationX(0);}});updateBack();}
  final Runnable revealBackRun=this::revealBack;
  void revealBack(){
    backRevealPending=false;h.removeCallbacks(revealBackRun);pageSlot.setTranslationX(0);pageSlot.setElevation(0);dimUnder.setVisibility(View.GONE);
    if(under.getVisibility()==View.VISIBLE){under.setTranslationX(0);under.bringToFront();Spring.on(under,Spring.ALPHA).tune(new float[]{0.18f,1f}).to(0,()->{under.setVisibility(View.GONE);under.setAlpha(1);holder.removeView(under);holder.addView(under,0);});}
    updateNav();updateBack();
  }
  void backInvoked(){
    if(backKind==B_NAV){backCommit(0);return;}
    int k=decideBack();
    if(k==B_NAV){backStart(1,0);if(StudioMotion.enabled(this))backCommit(0);else{backKind=B_NONE;under.setVisibility(View.GONE);dimUnder.setVisibility(View.GONE);pageSlot.setElevation(0);pageSlot.setTranslationX(0);active().web.goBack();}return;}
    otherBack(k);
  }
  void otherBack(int k){
    switch(k){
      case B_FULLSCREEN:exitFullscreenByUser();break;
      case B_DISMISS:{View v=overlay.getChildAt(overlay.getChildCount()-1);
        if(v instanceof SafariViews.Menu)((SafariViews.Menu)v).dismiss(null);
        else if(v instanceof SafariViews.Sheet)((SafariViews.Sheet)v).close();
        else if(v instanceof SafariReader)((SafariReader)v).close();
        else if(v.getTag(R.id.rose_slot) instanceof Runnable)((Runnable)v.getTag(R.id.rose_slot)).run();
        else overlay.removeView(v);break;}
      case B_OVERVIEW:overviewDone();break;
      case B_EDIT:if(bar.mode==SafariBar.FIND)endFind();else endEdit(true);break;
      case B_EXTERNAL:{SafariTab t=active();moveTaskToBack(true);if(t!=null)h.postDelayed(()->closeTab(t,false),400);break;}
      default:moveTaskToBack(true);
    }
  }
  @SuppressWarnings("deprecation")
  @Override public void onBackPressed(){backInvoked();}

  /** The page area: hosts the page, the snapshot underneath for back swipes, and the neighbour for tab swipes. */
  final class PageFrame extends FrameLayout {
    float dx0,dy0;boolean tracking,dragging;VelocityTracker vt;
    PageFrame(Context c){super(c);}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:dx0=e.getX();dy0=e.getY();dragging=false;tracking=dx0<dp(22)&&decideBack()==B_NAV&&backKind==B_NONE&&!backRevealPending&&!swiping;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{if(!tracking)return false;vt.addMovement(e);float dx=e.getX()-dx0,dy=e.getY()-dy0;int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
          if(dx>slop&&dx>Math.abs(dy)*1.2f){dragging=true;backStart(1,e.getX());getParent().requestDisallowInterceptTouchEvent(true);return true;}
          if(Math.abs(dy)>slop*2||dx<-slop)tracking=false;return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:backMove(e.getX());return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{dragging=false;tracking=false;float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}float W=Math.max(1,getWidth());
          if(e.getActionMasked()==MotionEvent.ACTION_UP&&(vx>500*d||(backS.value>0.4f&&vx>-200*d)))backCommit(vx/W);else backCancel();return true;}
      }
      return true;
    }
  }

  // ===============================================================================================================
  // Tab swipe on the address bar
  boolean swiping,swipeNew;SafariTab swipeTarget;int swipeDir;Spring swipeS;
  void tabSwipeBegin(){if(overview.showing||bar.mode!=SafariBar.BROWSE||backKind!=B_NONE||backRevealPending)return;SafariTab t=active();if(t!=null&&clean())snapshotPage(t);swiping=true;swipeS.snapQuiet(0);}
  void tabSwipeDrag(float dx){if(swiping)swipeS.snapQuiet(dx);}
  void applySwipe(float dx){
    float W=holder.getWidth(),gap=dp(16);int dir=dx<0?1:-1;SafariTab cur=active();if(cur==null)return;int ai=activeIndex;
    SafariTab nb=ai+dir>=0&&ai+dir<tabs.size()?tabs.get(ai+dir):null;boolean makeNew=nb==null&&dir==1&&!cur.blank();
    boolean has=nb!=null||makeNew;float shown=has?dx:dx*0.28f;
    pageSlot.setTranslationX(shown);
    if(has){neighbor.set(nb!=null?nb.shot:null,nb==null||nb.blank()?SafariViews.P.grouped:SafariViews.P.bg);neighbor.setTranslationX(shown+dir*(W+gap));neighbor.setVisibility(View.VISIBLE);}
    else neighbor.setVisibility(View.GONE);
    bar.swipe(shown/(W+gap),has?label(nb):null,has?dir:0);
    swipeTarget=nb;swipeNew=makeNew;swipeDir=dir;
  }
  String label(SafariTab t){if(t==null||t.blank())return "Search or enter website name";String s=SafariStore.searchTerms(t.url);return s!=null?s:SafariStore.displayHost(t.url);}
  void tabSwipeEnd(float vx,boolean cancel){
    if(!swiping)return;float dx=swipeS.value,W=holder.getWidth()+dp(16);boolean has=swipeTarget!=null||swipeNew;
    boolean commit=!cancel&&has&&Math.signum(dx)==-swipeDir&&(Math.abs(dx)>W*0.3f||(Math.abs(vx)>600*d&&Math.signum(vx)==Math.signum(dx)));
    if(commit){Haptics.tick(holder);SafariTab target=swipeTarget;boolean nw=swipeNew;swipeS.tune(new float[]{0.32f,1f}).fling(-swipeDir*W,vx,()->{endSwipe();if(nw)newTabNoAnim();else activate(target);});}
    else swipeS.tune(new float[]{0.34f,0.86f}).fling(0,vx,this::endSwipe);
  }
  void endSwipe(){swiping=false;pageSlot.setTranslationX(0);neighbor.setVisibility(View.GONE);bar.swipe(0,null,0);}
  void newTabNoAnim(){SafariTab t=new SafariTab(null,null);tabs.add(t);activate(t);}

  // ===============================================================================================================
  // Address field and suggestions
  void beginEdit(String initial){
    if(overview.showing)return;SafariTab t=active();if(bar.mode==SafariBar.FIND)endFind();
    String text=initial!=null?initial:t==null||t.blank()||"about:blank".equals(t.url)?"":SafariStore.searchTerms(t.url)!=null?SafariStore.searchTerms(t.url):t.url;
    bar.completing=true;bar.field.setText(text);bar.completing=false;bar.typed=text;
    bar.setMode(SafariBar.EDIT);
    panel.query("");panel.setVisibility(View.VISIBLE);if(StudioMotion.enabled(this)){panel.setAlpha(0);panel.setTranslationY(dp(14));Spring.to(panel,Spring.ALPHA,1,Spring.SNAPPY);Spring.to(panel,Spring.Y,0,new float[]{0.4f,0.9f});}else panel.setAlpha(1);
    bar.field.requestFocus();bar.field.selectAll();showKeyboard(bar.field);
    updateBack();
  }
  void endEdit(boolean cancel){
    if(bar.mode!=SafariBar.EDIT)return;hideKeyboard();bar.setMode(SafariBar.BROWSE);
    if(StudioMotion.enabled(this))Spring.on(panel,Spring.ALPHA).tune(Spring.SNAPPY).to(0,()->{if(bar.mode!=SafariBar.EDIT)panel.setVisibility(View.GONE);});else panel.setVisibility(View.GONE);
    SafariTab t=active();if(t!=null)bar.showPage(t.url,t.title,t.loading);updateBack();
  }
  void queryChanged(String q){panel.query(q);}
  void submitAddress(String text){String url=store.resolve(text);if(url==null)return;loadInActive(url);}
  void openFromStart(String url){loadInActive(url);}
  void loadInActive(String url){
    if(url==null)return;if(bar.mode==SafariBar.EDIT)endEdit(false);
    SafariTab t=active();if(t==null){newTab(url,false);return;}
    if(!t.blank()&&clean())snapshotPage(t);
    boolean wasBlank=t.blank()||t.web==null;t.url=url;t.error=null;t.loading=true;t.progress=10;
    if(wasBlank)activate(t);else{hideError();t.web.loadUrl(url);bar.showPage(url,t.title,true);bar.setProgress(10);}
    bar.expand(true);
  }
  void hideKeyboardKeepEditing(){View f=getCurrentFocus();if(f!=null)getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(),0);}
  void showKeyboard(View v){v.post(()->{InputMethodManager im=getSystemService(InputMethodManager.class);im.showSoftInput(v,InputMethodManager.SHOW_IMPLICIT);WindowInsetsController wc=getWindow().getInsetsController();if(wc!=null)wc.show(WindowInsets.Type.ime());});}
  /** Closes the keyboard even when nothing has focus any more (a field hidden first loses focus, and the keyboard stays). */
  @Override public void hideKeyboard(){View f=getCurrentFocus();getSystemService(InputMethodManager.class).hideSoftInputFromWindow((f!=null?f:root).getWindowToken(),0);
    WindowInsetsController wc=getWindow().getInsetsController();if(wc!=null)wc.hide(WindowInsets.Type.ime());if(f!=null)f.clearFocus();}

  // Find on page --------------------------------------------------------------------------------------------------
  void startFind(String q){
    if(!hasPage())return;if(bar.mode==SafariBar.EDIT){Spring.on(panel,Spring.ALPHA).tune(Spring.SNAPPY).to(0,()->panel.setVisibility(View.GONE));}
    SafariTab t=active();t.web.setFindListener((at,count,done)->bar.setFindCount(at,count,done));
    bar.setMode(SafariBar.FIND);bar.findField.setText(q==null?"":q);bar.findField.setSelection(bar.findField.getText().length());bar.findField.requestFocus();showKeyboard(bar.findField);
    if(q!=null&&!q.isEmpty())find(q);updateBack();
  }
  void find(String q){SafariTab t=active();if(t==null||t.web==null)return;if(q.isEmpty()){t.web.clearMatches();bar.setFindCount(0,0,true);}else t.web.findAllAsync(q);}
  void findNext(boolean forward){SafariTab t=active();if(t!=null&&t.web!=null){t.web.findNext(forward);Haptics.tick(bar);}}
  void endFind(){if(bar.mode!=SafariBar.FIND)return;SafariTab t=active();if(t!=null&&t.web!=null)t.web.clearMatches();bar.setMode(SafariBar.BROWSE);hideKeyboard();updateBack();}

  // ===============================================================================================================
  // Toolbar actions
  void goBack(){SafariTab t=active();if(t!=null&&t.web!=null&&t.web.canGoBack()){if(clean())snapshotPage(t);t.web.goBack();}}
  void goForward(){SafariTab t=active();if(t!=null&&t.web!=null&&t.web.canGoForward()){if(clean())snapshotPage(t);t.web.goForward();}}
  void reloadOrStop(){SafariTab t=active();if(t==null||t.web==null)return;if(t.loading)t.web.stopLoading();else{t.error=null;hideError();t.web.reload();}}
  void sharePage(){SafariTab t=active();if(t==null||t.blank())return;share(t.url,t.title);}
  void share(String url,String title){
    Intent s=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url);if(title!=null&&!title.isEmpty()){s.putExtra(Intent.EXTRA_SUBJECT,title);s.putExtra(Intent.EXTRA_TITLE,title);}
    try{startActivity(Intent.createChooser(s,null));}catch(Exception e){hud("Sharing isn't available.",null);}
  }
  void copy(String url){getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Link",url));if(Build.VERSION.SDK_INT<33)hud("Copied","copy");}
  void showLibrary(){if(sheet!=null)return;sheet=new SafariSheets.Library(this,0);sheet.open();}
  void showSettings(){if(sheet!=null)return;sheet=new SafariSheets.Settings(this);sheet.open();}
  void toggleBookmark(){
    SafariTab t=active();if(t==null||t.blank())return;Haptics.pick(bar);
    if(store.isBookmarked(t.url)){store.removeBookmark(t.url);hud("Removed from Favorites","star");}else{store.addBookmark(t.url,t.title);hudAdded();}
  }
  void hudAdded(){hud("Added to Favorites","star");}
  void hud(String s,String glyph){SafariViews.hud(hudLayer,s,glyph,insetTop);}

  void menu(Rect anchor,ArrayList<SafariViews.Item> items,boolean above){hideKeyboardKeepEditing();new SafariViews.Menu(this,items,260).show(overlay,anchor,above);}
  Rect inOverlay(View v,Rect local){Rect r=SafariViews.rectIn(v,overlay);return new Rect(r.left+local.left,r.top+local.top,r.left+local.right,r.top+local.bottom);}

  /** The aA page menu: text size, find, desktop site, hide toolbar, bookmark and settings. */
  void pageMenu(Rect local){
    SafariTab t=active();if(t==null||t.blank())return;ArrayList<SafariViews.Item> it=new ArrayList<>();
    it.add(SafariViews.Item.custom(zoomRow(t)));it.add(SafariViews.Item.divider());
    it.add(new SafariViews.Item("Show Reader","aa",this::showReader));
    it.add(new SafariViews.Item("Find on Page","find",()->startFind("")));
    if(claudeInstalled(this))it.add(new SafariViews.Item("Summarize with Claude","app",this::summarizePage));
    it.add(new SafariViews.Item(translated(t.url)?"View Original":"Translate to "+java.util.Locale.getDefault().getDisplayLanguage(),"globe",()->translate(t)));
    it.add(new SafariViews.Item("Hide Distracting Items","hide",()->startHiding(t)));
    if(!store.hidden(SafariStore.host(t.url)).isEmpty())it.add(new SafariViews.Item("Show Hidden Items","reload",()->{store.setHidden(SafariStore.host(t.url),new ArrayList<>());if(t.web!=null)t.web.reload();}));
    it.add(new SafariViews.Item(t.desktop?"Request Mobile Website":"Request Desktop Website",t.desktop?"phone":"desktop",()->{t.desktop=!t.desktop;if(t.web!=null){t.web.userAgent(t.desktop);t.web.reload();}}));
    it.add(new SafariViews.Item("Hide Toolbar","hide",()->bar.expand(false)));
    it.add(SafariViews.Item.divider());
    boolean saved=store.isBookmarked(t.url);
    it.add(new SafariViews.Item(saved?"Remove Bookmark":"Add Bookmark",saved?"star":"bookmark.add",this::toggleBookmark));
    it.add(new SafariViews.Item("Glint Browser Settings","gear",this::showSettings));
    if(store.blockTrackers()){int n=t.blocked.get();it.add(SafariViews.Item.divider());
      it.add(new SafariViews.Item(n==0?"No Trackers on This Page":n==1?"1 Tracker Prevented":n+" Trackers Prevented","lock",()->privacyReport(t)));}
    menu(inOverlay(bar,local),it,true);
  }
  View zoomRow(SafariTab t){
    LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);r.setMinimumHeight(dp(52));SafariViews.Pal P=SafariViews.P;
    TextView small=SafariViews.text(this,"A",14,560,P.label),big=SafariViews.text(this,"A",22,560,P.label),pct=SafariViews.text(this,"",17,430,P.label);
    small.setGravity(Gravity.CENTER);big.setGravity(Gravity.CENTER);pct.setGravity(Gravity.CENTER);Glint.numerals(pct);
    small.setContentDescription("Smaller text");big.setContentDescription("Larger text");
    int[] cur={t.web==null?100:t.web.getSettings().getTextZoom()};
    Runnable show=()->pct.setText(cur[0]+"%");show.run();
    View.OnClickListener step=v->{int i=0;for(int k=0;k<ZOOMS.length;k++)if(ZOOMS[k]<=cur[0])i=k;int n=v==big?Math.min(ZOOMS.length-1,i+1):Math.max(0,cur[0]>ZOOMS[i]?i:i-1);cur[0]=ZOOMS[n];
      if(t.web!=null)t.web.getSettings().setTextZoom(cur[0]);store.setZoom(t.url,cur[0]);show.run();Haptics.tick(v);};
    small.setOnClickListener(step);big.setOnClickListener(step);pct.setOnClickListener(v->{cur[0]=100;if(t.web!=null)t.web.getSettings().setTextZoom(100);store.setZoom(t.url,100);show.run();Haptics.tick(v);});
    small.setBackground(SafariViews.pressable(0,0));big.setBackground(SafariViews.pressable(0,0));
    r.addView(small,new LinearLayout.LayoutParams(0,dp(52),1));View s1=new View(this);s1.setBackgroundColor(P.sep);r.addView(s1,new LinearLayout.LayoutParams(Math.max(1,dp(0.33f)),dp(28)));
    r.addView(pct,new LinearLayout.LayoutParams(0,dp(52),1.2f));View s2=new View(this);s2.setBackgroundColor(P.sep);r.addView(s2,new LinearLayout.LayoutParams(Math.max(1,dp(0.33f)),dp(28)));
    r.addView(big,new LinearLayout.LayoutParams(0,dp(52),1));
    return r;
  }
  /** Holding the address: copy it, or paste and go. */
  void addressMenu(View v,Rect local){
    SafariTab t=active();ArrayList<SafariViews.Item> it=new ArrayList<>();
    if(t!=null&&!t.blank())it.add(new SafariViews.Item("Copy","copy",()->copy(t.url)));
    String clip=null;try{ClipboardManager cm=getSystemService(ClipboardManager.class);if(cm.hasPrimaryClip()&&cm.getPrimaryClip().getItemCount()>0){CharSequence cs=cm.getPrimaryClip().getItemAt(0).coerceToText(this);if(cs!=null)clip=cs.toString().trim();}}catch(Exception ignored){}
    if(clip!=null&&!clip.isEmpty()&&clip.length()<4000){String c=clip;String r=store.resolve(c);boolean go=r!=null&&!r.startsWith(SafariStore.ENGINE_URLS[store.engine()]);
      it.add(new SafariViews.Item(go?"Paste and Go":"Paste and Search",go?"globe":"search",()->loadInActive(store.resolve(c))));}
    if(it.isEmpty())return;menu(inOverlay(bar,local),it,true);
  }
  /** Holding the tabs button. */
  void tabsMenu(View v){
    ArrayList<SafariViews.Item> it=new ArrayList<>();SafariTab t=active();
    it.add(new SafariViews.Item(privateMode?"New Private Tab":"New Tab","newtab",()->{newTab(null,false);beginEdit(null);}));
    if(!privateMode)it.add(new SafariViews.Item("New Private Tab","private",()->openPrivate(true)));
    else it.add(new SafariViews.Item("Leave Private Browsing","tabs",()->switchMode(false)));
    it.add(SafariViews.Item.divider());
    if(t!=null)it.add(new SafariViews.Item("Close This Tab","xmark",()->closeTab(t,false)).red());
    if(tabs.size()>1)it.add(new SafariViews.Item("Close All "+tabs.size()+" Tabs","xmark",()->SafariViews.alert(overlay,"Close All "+tabs.size()+" Tabs?",null,new String[]{"Close All Tabs","Cancel"},0,1,i->{if(i==0){for(SafariTab x:new ArrayList<>(tabs))closeTab(x,false);}})).red());
    menu(SafariViews.rectIn(v,overlay),it,true);
  }
  /** Holding back or forward lists the pages in that direction. */
  void historyMenu(View v,boolean back){
    SafariTab t=active();if(t==null||t.web==null)return;WebBackForwardList l=t.web.copyBackForwardList();int cur=l.getCurrentIndex();ArrayList<SafariViews.Item> it=new ArrayList<>();
    for(int k=1;k<=12;k++){int idx=back?cur-k:cur+k;if(idx<0||idx>=l.getSize())break;WebHistoryItem item=l.getItemAtIndex(idx);String title=item.getTitle()==null||item.getTitle().isEmpty()?SafariStore.displayHost(item.getUrl()):item.getTitle();final int steps=back?-k:k;
      it.add(new SafariViews.Item(title,null,()->{if(clean())snapshotPage(t);t.web.goBackOrForward(steps);}));}
    if(it.isEmpty())return;Haptics.pick(v);menu(SafariViews.rectIn(v,overlay),it,true);
  }

  // ===============================================================================================================
  // Tab overview
  Rect pageRect(){Rect r=SafariViews.rectIn(holder,overview);return r;}
  void openOverview(boolean animate){
    if(overview.showing||swiping||backKind!=B_NONE)return;if(bar.mode==SafariBar.EDIT)endEdit(true);if(bar.mode==SafariBar.FIND)endFind();closeOverlays();
    SafariTab t=active();
    if(t==null||!animate||!clean()){overview.show(t==null?null:t.shot,t==null?null:pageRect(),false);return;}
    capture(b->{if(b!=null)t.shot=b;overview.show(t.shot,pageRect(),true);});
  }
  void overviewShown(){updateBack();SafariTab t=active();if(t!=null&&t.web!=null)t.web.onPause();}
  void overviewPick(SafariTab t){overview.pick(t,pageRect());}
  void overviewWillClose(SafariTab t){if(t!=active()||pageSlot.getChildCount()==0||(t.web!=null&&t.web.getParent()!=pageSlot&&!t.blank()))activate(t);else if(t.web!=null)t.web.onResume();}
  void overviewHidden(){updateBack();}
  void overviewDone(){if(tabs.isEmpty()){newTab(null,false);fadeOverview(null);return;}SafariTab t=active();overviewPick(t!=null?t:tabs.get(tabs.size()-1));}
  void overviewNewTab(){newTab(null,false);fadeOverview(()->beginEdit(null));}
  void fadeOverview(Runnable then){if(!StudioMotion.enabled(this)){overview.hide();if(then!=null)then.run();return;}Spring.on(overview,Spring.ALPHA).tune(new float[]{0.26f,1f}).to(0,()->{overview.hide();overview.setAlpha(1);if(then!=null)then.run();});}
  void closeOverlays(){for(int i=overlay.getChildCount()-1;i>=0;i--){View v=overlay.getChildAt(i);if(v instanceof SafariViews.Menu)((SafariViews.Menu)v).dismiss(null);}}

  /** Normal ⇄ Private Browsing. Private tabs live in their own process with a separate WebView data directory. */
  void switchMode(boolean toPrivate){
    if(toPrivate==privateMode)return;Bundle fade=ActivityOptions.makeCustomAnimation(this,android.R.anim.fade_in,android.R.anim.fade_out).toBundle();
    if(toPrivate)openPrivate(false);
    else{store.setLastPrivate(false);startActivity(new Intent(this,SafariActivity.class).putExtra(EXTRA_OVERVIEW,true),fade);}
  }
  void openPrivate(boolean newTab){
    store.setLastPrivate(true);Bundle fade=ActivityOptions.makeCustomAnimation(this,android.R.anim.fade_in,android.R.anim.fade_out).toBundle();
    startActivity(new Intent(this,SafariPrivateActivity.class).putExtra(newTab?EXTRA_NEW_TAB:EXTRA_OVERVIEW,true),fade);
  }

  // ===============================================================================================================
  // Sheets host
  float stageRadius;
  @Override public FrameLayout overlay(){return overlay;}
  @Override public int insetTop(){return insetTop;}
  @Override public int insetBottom(){return insetBottom;}
  @Override public void sheetClosed(SafariViews.Sheet s){if(sheet==s)sheet=null;updateStatusColor();}
  /** Card stacking: the screen behind a sheet shrinks, rounds its corners and dims, as on iPhone. */
  @Override public void stack(float t){
    float w=stage.getWidth();if(w==0)return;t=Math.max(0,Math.min(1.05f,t));float s=1-0.07f*t;
    stage.setPivotX(w/2f);stage.setPivotY(0);stage.setScaleX(s);stage.setScaleY(s);stage.setTranslationY((insetTop+dp(6))*t);
    stageRadius=dp(14)*Math.min(1,t*1.6f);if(t>0.001f){if(!stage.getClipToOutline())stage.setClipToOutline(true);stage.invalidateOutline();}else stage.setClipToOutline(false);
    stage.setAlpha(1-0.18f*Math.min(1,t));
    if(t>0.5f)systemBarIcons(0xFF000000);else updateStatusColor();
  }

  // ===============================================================================================================
  // Website requests: windows, external apps, permissions, files, downloads, fullscreen, dialogs, long press
  boolean newWindow(SafariTab from,boolean gesture,Message msg){
    if(!gesture&&store.blockPopups())return false;
    SafariTab cur=active();if(cur!=null&&clean())snapshotPage(cur);
    SafariTab t=new SafariTab("about:blank",null);t.opener=from;tabs.add(Math.min(tabs.indexOf(from)+1,tabs.size()),t);
    t.web=new SafariWeb(this,t);
    WebView.WebViewTransport tr=(WebView.WebViewTransport)msg.obj;tr.setWebView(t.web);msg.sendToTarget();
    t.loading=true;activate(t);
    if(StudioMotion.enabled(this)){pageSlot.setTranslationY(dp(60));pageSlot.setScaleX(0.94f);pageSlot.setScaleY(0.94f);Spring.to(pageSlot,Spring.Y,0,new float[]{0.42f,0.86f});Spring.to(pageSlot,Spring.SCALE,1,new float[]{0.42f,0.86f});}
    return true;
  }
  void closeWindow(SafariTab t){closeTab(t,false);}

  /** Links for other apps (intent:, tel:, mailto:, maps…) are handed to Android; unprompted redirects ask first. */
  void openExternal(SafariTab t,String url,boolean gesture){
    Intent intent;PackageManager pm=getPackageManager();
    if(url.startsWith("intent:")){
      try{intent=Intent.parseUri(url,Intent.URI_INTENT_SCHEME);}catch(Exception e){return;}
      intent.addCategory(Intent.CATEGORY_BROWSABLE);intent.setComponent(null);intent.setSelector(null);intent.setClipData(null);
      intent.setFlags(intent.getFlags()&~(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
      if(pm.resolveActivity(intent,0)==null){String fb=intent.getStringExtra("browser_fallback_url");if(SafariStore.web(fb)&&t.web!=null){t.web.loadUrl(SafariStore.upgrade(fb));return;}
        if(intent.getPackage()!=null){intent=new Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+Uri.encode(intent.getPackage()))).addCategory(Intent.CATEGORY_BROWSABLE);}}
    }else intent=new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
    ResolveInfo ri=pm.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
    if(ri==null){hud("No app can open this link.",null);return;}
    String app=ri.activityInfo==null||"android".equals(ri.activityInfo.packageName)?"another app":"“"+ri.loadLabel(pm)+"”";final Intent go=intent;
    boolean emptyTab=t.web==null||!t.web.canGoBack()&&(t.url==null||"about:blank".equals(t.url)||t.opener!=null);
    Runnable launch=()->{try{startActivity(go);}catch(Exception e){hud("No app can open this link.",null);return;}if(emptyTab&&tabs.size()>1&&t.opener!=null)closeTab(t,false);};
    if(gesture)launch.run();
    else SafariViews.alert(overlay,"Open in "+app+"?",null,new String[]{"Cancel","Open"},-1,1,i->{if(i==1)launch.run();});
  }

  final HashMap<String,Boolean> geoDecisions=new HashMap<>();Runnable pendingGeo;
  boolean hasLocation(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
  void geolocation(SafariTab t,String origin,GeolocationPermissions.Callback cb){
    Boolean prior=geoDecisions.get(origin);if(prior!=null){cb.invoke(origin,prior&&hasLocation(),false);return;}
    String host=SafariStore.displayHost(origin);
    SafariViews.alert(overlay,"“"+host+"” Would Like to Use Your Current Location",privateMode?"This website will use your location only while you use it.":"Your location is shared only with this website, while you use it.",new String[]{"Don't Allow","Allow"},-1,1,i->{
      boolean allow=i==1;geoDecisions.put(origin,allow);if(!allow){cb.invoke(origin,false,false);return;}
      if(hasLocation())cb.invoke(origin,true,false);
      else{pendingGeo=()->cb.invoke(origin,hasLocation(),false);requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},REQ_LOCATION);}
    });
  }
  PermissionRequest pendingMedia;
  void mediaPermission(SafariTab t,PermissionRequest r){
    boolean cam=false,mic=false,drm=false;for(String s:r.getResources()){if(PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(s))cam=true;else if(PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(s))mic=true;else if(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(s))drm=true;}
    if(!cam&&!mic){if(drm)r.grant(new String[]{PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});else r.deny();return;}
    String host=SafariStore.displayHost(r.getOrigin().toString());String what=cam&&mic?"Camera and Microphone":cam?"Camera":"Microphone";final boolean c=cam,m=mic;
    pendingMedia=r;
    SafariViews.alert(overlay,"“"+host+"” Would Like to Access the "+what,null,new String[]{"Don't Allow","Allow"},-1,1,i->{
      if(pendingMedia!=r)return;if(i==0){pendingMedia=null;r.deny();return;}
      ArrayList<String> need=new ArrayList<>();if(c&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)need.add(Manifest.permission.CAMERA);if(m&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)need.add(Manifest.permission.RECORD_AUDIO);
      if(need.isEmpty())grantMedia();else requestPermissions(need.toArray(new String[0]),REQ_MEDIA);
    });
  }
  void grantMedia(){
    PermissionRequest r=pendingMedia;pendingMedia=null;if(r==null)return;ArrayList<String> ok=new ArrayList<>();
    for(String s:r.getResources()){if(PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(s)&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)ok.add(s);
      else if(PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(s)&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)ok.add(s);
      else if(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(s))ok.add(s);}
    try{if(ok.isEmpty())r.deny();else r.grant(ok.toArray(new String[0]));}catch(Exception ignored){}
  }
  void mediaPermissionCancelled(PermissionRequest r){if(pendingMedia==r)pendingMedia=null;}
  @Override public void onRequestPermissionsResult(int code,String[] p,int[] res){
    super.onRequestPermissionsResult(code,p,res);
    if(code==REQ_LOCATION&&pendingGeo!=null){Runnable g=pendingGeo;pendingGeo=null;g.run();}
    if(code==REQ_MEDIA)grantMedia();
  }

  ValueCallback<Uri[]> fileCb;
  boolean chooseFile(ValueCallback<Uri[]> cb,WebChromeClient.FileChooserParams params){
    if(fileCb!=null){fileCb.onReceiveValue(null);}fileCb=cb;
    try{Intent i=params.createIntent();i.addCategory(Intent.CATEGORY_OPENABLE);if(params.getMode()==WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,REQ_FILE);}
    catch(Exception e){fileCb=null;cb.onReceiveValue(null);hud("No file picker is available.",null);}
    return true;
  }
  // ---------------------------------------------------------------------------------------------------------------
  // Reader, Privacy Report, bookmark import and passwords
  void showReader(){
    SafariTab t=active();if(t==null||t.web==null)return;String url=t.url;
    t.web.evaluateJavascript(SafariReader.EXTRACT,json->{
      try{org.json.JSONObject o=new org.json.JSONObject(json);
        if(!o.optBoolean("ok")||o.optInt("words")<120){hud("Reader isn't available for this page","aa");return;}
        if(reader!=null)return;reader=new SafariReader(this,o,url);hideKeyboardKeepEditing();reader.show(overlay);
      }catch(Exception e){hud("Reader isn't available for this page","aa");}
    });
  }
  // Summarize with Claude: the article goes to the Claude app, which you already use; nothing is sent anywhere else.
  static boolean claudeInstalled(Context c){try{c.getPackageManager().getPackageInfo("com.anthropic.claude",0);return true;}catch(Exception e){return false;}}
  void summarizePage(){
    SafariTab t=active();if(t==null||t.web==null)return;String url=t.url,title=t.title;
    t.web.evaluateJavascript(SafariReader.EXTRACT,json->{String text="";try{org.json.JSONObject o=new org.json.JSONObject(json);if(o.optBoolean("ok"))text=o.optString("text");}catch(Exception ignored){}
      summarize(title,url,text);});
  }
  void summarize(String title,String url,String text){
    String body="Summarize this page in a few short bullet points, then tell me anything surprising or important.\n\n"+(title==null?"":title+"\n")+url
      +(text==null||text.isEmpty()?"":"\n\n"+(text.length()>14000?text.substring(0,14000)+"…":text));
    Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,body).putExtra(Intent.EXTRA_SUBJECT,title==null?"":title).setPackage("com.anthropic.claude");
    try{startActivity(i);}catch(Exception e){try{startActivity(Intent.createChooser(i.setPackage(null),"Summarize with"));}catch(Exception ignored){}}
  }

  // Translate: Google Translate's web proxy (the page address goes to Google), and back to the original.
  static boolean translated(String url){return SafariStore.host(url).endsWith(".translate.goog");}
  void translate(SafariTab t){
    if(translated(t.url)){Uri u=Uri.parse(t.url);String h=u.getHost().replace(".translate.goog","");
      // translate.goog encodes dots as dashes and real dashes as double dashes.
      h=h.replace("--","\u0000").replace("-",".").replace("\u0000","-");
      Uri.Builder b=new Uri.Builder().scheme("https").authority(h).encodedPath(u.getEncodedPath());
      for(String k:u.getQueryParameterNames())if(!k.startsWith("_x_tr_"))for(String v:u.getQueryParameters(k))b.appendQueryParameter(k,v);
      loadInActive(b.build().toString());return;}
    String lang=java.util.Locale.getDefault().getLanguage();
    loadInActive("https://translate.google.com/translate?sl=auto&tl="+lang+"&hl="+lang+"&u="+Uri.encode(t.url));
  }

  // Hide Distracting Items: tap things on the page to make them disappear; remembered for the site.
  static final String PICK="(function(){if(window.__glintPick)return;window.__glintPick=true;window.__glintHidden=window.__glintHidden||[];"
    +"function sel(e){if(e.id&&/^[A-Za-z][\\w-]*$/.test(e.id))return '#'+e.id;var p=[];while(e&&e.nodeType===1&&e!==document.body&&p.length<6){var s=e.tagName.toLowerCase();"
    +"var c=(typeof e.className==='string'?e.className:'').trim().split(/\\s+/).filter(function(x){return /^[A-Za-z][\\w-]*$/.test(x)}).slice(0,2);if(c.length)s+='.'+c.join('.');"
    +"var par=e.parentElement;if(par){var same=Array.prototype.filter.call(par.children,function(x){return x.tagName===e.tagName});if(same.length>1)s+=':nth-of-type('+(same.indexOf(e)+1)+')';}"
    +"p.unshift(s);if(e.id)break;e=par;}return p.join(' > ');}"
    +"var box=document.createElement('div');box.style.cssText='position:fixed;pointer-events:none;z-index:2147483647;border:2px solid #0A84FF;background:rgba(10,132,255,.14);border-radius:8px;transition:all .12s';document.documentElement.appendChild(box);window.__glintBox=box;"
    +"function pick(e){var t=e.target;while(t&&t!==document.body&&t.getBoundingClientRect().width<60)t=t.parentElement;return t;}"
    +"window.__glintMove=function(e){var t=pick(e);if(!t||t===document.body)return;var r=t.getBoundingClientRect();box.style.left=r.left+'px';box.style.top=r.top+'px';box.style.width=r.width+'px';box.style.height=r.height+'px';};"
    +"window.__glintTap=function(e){e.preventDefault();e.stopPropagation();var t=pick(e);if(!t||t===document.body||t===document.documentElement)return;var s=sel(t);"
    +"t.style.transition='opacity .35s, transform .35s, filter .35s';t.style.opacity='0';t.style.transform='scale(.94)';t.style.filter='blur(6px)';setTimeout(function(){t.style.display='none';box.style.width='0';},360);window.__glintHidden.push(s);};"
    +"document.addEventListener('pointerover',window.__glintMove,true);document.addEventListener('click',window.__glintTap,true);})()";
  static final String UNPICK="(function(){window.__glintPick=false;document.removeEventListener('pointerover',window.__glintMove,true);document.removeEventListener('click',window.__glintTap,true);"
    +"if(window.__glintBox)window.__glintBox.remove();var h=window.__glintHidden||[];window.__glintHidden=[];return h;})()";
  View hidingBar;
  void startHiding(SafariTab t){
    if(t.web==null||hidingBar!=null)return;t.web.evaluateJavascript(PICK,null);
    LinearLayout b=new LinearLayout(this);b.setGravity(Gravity.CENTER_VERTICAL);b.setBackground(SafariViews.round(SafariViews.P.dark?0xFF2C2C2E:0xFFF2F2F7,dp(24)));b.setElevation(dp(8));b.setPadding(dp(18),0,dp(6),0);
    TextView msg=SafariViews.text(this,"Tap items to hide them",15,500,SafariViews.P.label);b.addView(msg);
    TextView done=SafariViews.text(this,"Done",16,620,SafariViews.P.blue);done.setPadding(dp(16),0,dp(14),0);done.setGravity(Gravity.CENTER_VERTICAL);b.addView(done,new LinearLayout.LayoutParams(-2,-1));
    done.setOnClickListener(v->{Haptics.tick(v);endHiding(t);});
    FrameLayout.LayoutParams l=new FrameLayout.LayoutParams(-2,dp(48),Gravity.TOP|Gravity.CENTER_HORIZONTAL);l.topMargin=insetTop+dp(10);hudLayer.addView(b,l);hidingBar=b;
  }
  void endHiding(SafariTab t){
    if(hidingBar!=null){hudLayer.removeView(hidingBar);hidingBar=null;}if(t.web==null)return;String host=SafariStore.host(t.url);
    t.web.evaluateJavascript(UNPICK,json->{try{org.json.JSONArray a=new org.json.JSONArray(json);if(a.length()==0)return;ArrayList<String> list=store.hidden(host);
      for(int i=0;i<a.length();i++){String s=a.optString(i);if(!s.isEmpty()&&s.length()<400&&!list.contains(s))list.add(s);}store.setHidden(host,list);
      hud(a.length()==1?"1 item hidden on this site":a.length()+" items hidden on this site","hide");}catch(Exception ignored){}});
  }
  /** Applies a site's hidden items as it loads. */
  void applyHidden(SafariTab t,String url){
    ArrayList<String> list=store.hidden(SafariStore.host(url));if(list.isEmpty()||t.web==null)return;
    org.json.JSONArray a=new org.json.JSONArray(list);
    t.web.evaluateJavascript("(function(l){var css=l.map(function(s){return s+'{display:none!important}'}).join('\\n');var st=document.getElementById('__glintHide')||document.createElement('style');st.id='__glintHide';st.textContent=css;(document.head||document.documentElement).appendChild(st);})("+a+")",null);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Tab Groups and Profiles
  String groupLabel(){String g=store.groupName(store.group);return isWork()?"Work · "+g:g;}
  void switchGroup(String id){
    if(privateMode){switchMode(false);return;}
    if(id.equals(store.group))return;saveTabsNow();
    for(SafariTab t:tabs)sleep(t);tabs.clear();activeIndex=-1;store.setGroup(id);
    for(SafariStore.SavedTab s:store.loadTabs())tabs.add(new SafariTab(s.id,s.url,s.title));
    if(tabs.isEmpty())tabs.add(new SafariTab(null,null));
    activeIndex=Math.max(0,Math.min(tabs.size()-1,store.activeTab()));activate(active());
    if(overview.showing)overview.build();else overview.updateChrome();hud(store.groupName(id),"tabs");
  }
  void groupMenu(Rect anchor){
    ArrayList<SafariViews.Item> it=new ArrayList<>();
    it.add(new SafariViews.Item("Private","private",()->switchMode(true)).check(privateMode));
    it.add(new SafariViews.Item("Tabs","tabs",()->switchGroup("")).check(!privateMode&&store.group.isEmpty()));
    for(String[] g:store.groups())it.add(new SafariViews.Item(g[1],"tabs",()->switchGroup(g[0])).check(!privateMode&&store.group.equals(g[0])));
    it.add(SafariViews.Item.divider());
    it.add(new SafariViews.Item("New Empty Tab Group","plus",()->prompt("New Tab Group","Name","",n->{String id=store.addGroup(n);switchGroup(id);})));
    int real=0;for(SafariTab t:tabs)if(!t.blank())real++;
    if(!privateMode&&real>0){final int n0=real;it.add(new SafariViews.Item("New Tab Group with "+n0+(n0==1?" Tab":" Tabs"),"newtab",()->prompt("New Tab Group","Name","",n->moveTabsToNewGroup(n))));}
    if(!privateMode&&!store.group.isEmpty()){String id=store.group,name=store.groupName(id);
      it.add(new SafariViews.Item("Rename “"+name+"”…","find",()->prompt("Rename Tab Group","Name",name,n->{store.renameGroup(id,n);overview.updateChrome();})));
      it.add(new SafariViews.Item("Delete “"+name+"”","trash",()->SafariViews.alert(overlay,"Delete “"+name+"”?","Its "+tabs.size()+(tabs.size()==1?" tab":" tabs")+" will be closed.",new String[]{"Delete","Cancel"},0,1,i->{if(i==0){String gone=store.group;switchGroup("");store.deleteGroup(gone);overview.updateChrome();}})).red());}
    it.add(SafariViews.Item.divider());
    it.add(new SafariViews.Item("Personal","phone",()->switchProfile(false)).check(!isWork()&&!privateMode));
    it.add(new SafariViews.Item("Work","desktop",()->switchProfile(true)).check(isWork()));
    menu(anchor,it,true);
  }
  void moveTabsToNewGroup(String name){
    if(privateMode)return;saveTabsNow();String id=store.addGroup(name);
    ArrayList<SafariTab> moving=new ArrayList<>();for(SafariTab t:tabs)if(!t.blank())moving.add(t);
    store.saveTabsTo(id,moving,0);
    for(SafariTab t:tabs)sleep(t);tabs.clear();tabs.add(new SafariTab(null,null));activeIndex=0;saveTabsNow();
    switchGroup(id);
  }
  /** Work and Personal are separate apps on the phone (separate processes), so their logins never mix. */
  void switchProfile(boolean work){
    if(work==isWork()&&!privateMode)return;
    Bundle fade=ActivityOptions.makeCustomAnimation(this,android.R.anim.fade_in,android.R.anim.fade_out).toBundle();
    if(privateMode)store.setLastPrivate(false);
    startActivity(new Intent(this,work?SafariWorkActivity.class:SafariActivity.class).putExtra(EXTRA_OVERVIEW,true),fade);
  }
  /** A small card asking for one line of text (a Tab Group's name). */
  void prompt(String title,String hint,String initial,java.util.function.Consumer<String> done){
    SafariViews.Pal P=SafariViews.P;FrameLayout scrim=new FrameLayout(this);scrim.setBackgroundColor(0x66000000);scrim.setClickable(true);
    LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(SafariViews.round(P.dark?0xFF2C2C2E:0xFFFFFFFF,dp(22)));card.setPadding(dp(20),dp(18),dp(20),dp(8));card.setElevation(dp(12));
    TextView t=SafariViews.text(this,title,17,620,P.label);t.setGravity(Gravity.CENTER);card.addView(t);
    EditText e=new EditText(this);Glint.style(e,17,430,P.label);e.setHint(hint);e.setHintTextColor(P.label2);e.setText(initial);e.setSingleLine();e.setSelectAllOnFocus(true);
    e.setBackground(SafariViews.round(P.dark?0xFF1C1C1E:0xFFF2F2F7,dp(10)));e.setPadding(dp(12),dp(10),dp(12),dp(10));
    LinearLayout.LayoutParams el=new LinearLayout.LayoutParams(-1,-2);el.topMargin=dp(14);card.addView(e,el);
    LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.END);
    Runnable close=()->{InputMethodManager im=getSystemService(InputMethodManager.class);im.hideSoftInputFromWindow(e.getWindowToken(),0);overlay.removeView(scrim);};
    TextView cancel=SafariViews.text(this,"Cancel",17,430,P.blue),ok=SafariViews.text(this,"Save",17,620,P.blue);
    cancel.setPadding(dp(14),dp(14),dp(14),dp(10));ok.setPadding(dp(14),dp(14),dp(4),dp(10));
    Runnable save=()->{String n=e.getText().toString().trim();if(n.isEmpty())return;close.run();done.accept(n.length()>40?n.substring(0,40):n);};
    cancel.setOnClickListener(v->close.run());ok.setOnClickListener(v->save.run());e.setOnEditorActionListener((v,id,ev)->{save.run();return true;});
    row.addView(cancel);row.addView(ok);card.addView(row);
    FrameLayout.LayoutParams cl=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);cl.leftMargin=cl.rightMargin=dp(36);cl.bottomMargin=dp(140);scrim.addView(card,cl);
    scrim.setTag(R.id.rose_slot,close);overlay.addView(scrim,new FrameLayout.LayoutParams(-1,-1));
    e.requestFocus();showKeyboard(e);
  }

  void privacyReport(SafariTab t){
    int n=t.blocked.get();String host=SafariStore.displayHost(t.url);
    String msg;if(n==0)msg="Glint Browser didn't find any known trackers on "+host+".";
    else{StringBuilder b=new StringBuilder();synchronized(t.blockedSites){for(String s:t.blockedSites){if(b.length()>0)b.append(", ");b.append(s);}}
      msg="Glint Browser stopped "+host+" from loading "+(n==1?"a tracker":n+" requests to trackers")+" that follow you across websites: "+b+".";}
    SafariViews.alert(overlay,"Privacy Report",msg,new String[]{"OK"},-1,0,i->{});
  }
  void importBookmarks(){
    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
      .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/html","application/json","application/octet-stream","text/plain"});
    try{startActivityForResult(i,REQ_IMPORT);}catch(Exception e){hud("Can't open Files","warning");}
  }
  void imported(Uri u){
    store.io.execute(()->{int n=-1;
      try(java.io.InputStream in=getContentResolver().openInputStream(u)){byte[] b=SafariStore.readAll(in);ArrayList<SafariStore.Entry> list=SafariImport.parse(b);
        final ArrayList<SafariStore.Entry> found=list;h.post(()->{int added=store.importBookmarks(found);
          if(found.isEmpty())hud("No bookmarks in that file","warning");else hud(added==0?"Already imported":"Imported "+added+(added==1?" bookmark":" bookmarks"),"star");});
      }catch(Exception e){h.post(()->hud("Couldn't read that file","warning"));}
    });
  }
  /** The phone's password manager (whichever autofill service is chosen), where saved passwords live. */
  void openPasswords(){
    String svc=android.provider.Settings.Secure.getString(getContentResolver(),"autofill_service");String pkg=svc==null?null:svc.split("/")[0];
    try{
      if("com.samsung.android.samsungpassautofill".equals(pkg)){startActivity(new Intent("com.samsung.android.samsungpass.action.SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}
      if(pkg!=null&&pkg.equals("com.google.android.gms")){loadInActive("https://passwords.google.com/");return;}
      Intent l=pkg==null?null:getPackageManager().getLaunchIntentForPackage(pkg);if(l!=null){startActivity(l);return;}
    }catch(Exception ignored){}
    choosePasswordManager();
  }
  /** Settings → Passwords, passkeys and autofill: pick Google to fill the passwords saved in Chrome. */
  void choosePasswordManager(){
    try{startActivity(new Intent("android.settings.CREDENTIAL_PROVIDER",Uri.parse("package:"+getPackageName())));}
    catch(Exception e){try{startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));}catch(Exception ignored){}}
  }
  String passwordManagerName(){
    String svc=android.provider.Settings.Secure.getString(getContentResolver(),"autofill_service");if(svc==null||svc.isEmpty())return "None";
    String pkg=svc.split("/")[0];if(pkg.startsWith("com.samsung.android.samsungpass"))return "Samsung Pass";if(pkg.equals("com.google.android.gms"))return "Google";
    try{return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception e){return pkg;}
  }

  @Override protected void onActivityResult(int code,int result,Intent data){
    super.onActivityResult(code,result,data);
    if(code==REQ_IMPORT&&result==RESULT_OK&&data!=null&&data.getData()!=null)imported(data.getData());
    if(code==REQ_FILE&&fileCb!=null){Uri[] out=null;
      if(result==RESULT_OK&&data!=null){ClipData cd=data.getClipData();if(cd!=null&&cd.getItemCount()>0){out=new Uri[cd.getItemCount()];for(int i=0;i<out.length;i++)out[i]=cd.getItemAt(i).getUri();}else if(data.getData()!=null)out=new Uri[]{data.getData()};}
      fileCb.onReceiveValue(out);fileCb=null;}
    if(code==REQ_ROLE&&sheet instanceof SafariSheets.Settings)((SafariSheets.Settings)sheet).build();
  }

  void download(SafariTab t,String url,String ua,String disposition,String mime,long length){
    if(url==null)return;
    if(!SafariStore.web(url)){hud("This file can't be downloaded.",null);return;}
    String name=URLUtil.guessFileName(url,disposition,mime);String size=length>0?android.text.format.Formatter.formatShortFileSize(this,length):null;
    boolean emptyTab=t.web!=null&&!t.web.canGoBack()&&t.opener!=null;
    SafariViews.alert(overlay,"Do you want to download “"+name+"”?",size,new String[]{"Cancel","Download"},-1,1,i->{
      if(i==1){
        try{DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url));String ck=CookieManager.getInstance().getCookie(url);if(ck!=null)r.addRequestHeader("Cookie",ck);
          if(ua!=null)r.addRequestHeader("User-Agent",ua);if(t.url!=null&&SafariStore.web(t.url))r.addRequestHeader("Referer",t.url);
          r.setTitle(name);if(mime!=null&&!mime.isEmpty())r.setMimeType(mime);r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
          r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
          getSystemService(DownloadManager.class).enqueue(r);hud("Downloading “"+name+"”","download");Haptics.confirm(holder);
        }catch(Exception e){hud("The download couldn't start.",null);}
      }
      if(emptyTab&&tabs.contains(t)&&tabs.size()>1)closeTab(t,false);
    });
  }

  View fsView,fsHost;WebChromeClient.CustomViewCallback fsCb;int fsOrientation;
  void enterFullscreen(View view,WebChromeClient.CustomViewCallback cb){
    if(fsView!=null){cb.onCustomViewHidden();return;}fsView=view;fsCb=cb;
    FrameLayout host=new FrameLayout(this);host.setBackgroundColor(Color.BLACK);host.addView(view,new FrameLayout.LayoutParams(-1,-1));fsHost=host;root.addView(host,new FrameLayout.LayoutParams(-1,-1));
    WindowInsetsController wc=getWindow().getInsetsController();if(wc!=null){wc.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);wc.hide(WindowInsets.Type.systemBars());}
    fsOrientation=getRequestedOrientation();setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER);updateBack();
  }
  void exitFullscreen(){
    if(fsView==null)return;root.removeView(fsHost);fsHost=null;fsView=null;fsCb=null;
    WindowInsetsController wc=getWindow().getInsetsController();if(wc!=null)wc.show(WindowInsets.Type.systemBars());
    setRequestedOrientation(fsOrientation);updateBack();
  }
  void exitFullscreenByUser(){WebChromeClient.CustomViewCallback c=fsCb;exitFullscreen();if(c!=null)c.onCustomViewHidden();}

  boolean jsDialog(SafariTab t,String url,String message,JsResult r,boolean confirm){
    if(t!=active()||isFinishing()){r.cancel();return true;}
    String host=SafariStore.displayHost(url);
    SafariViews.alert(overlay,host,message,confirm?new String[]{"Cancel","OK"}:new String[]{"Close"},-1,confirm?1:0,i->{if(confirm&&i==1||!confirm)r.confirm();else r.cancel();});
    return true;
  }

  /** Holding a link or image: open in a new tab or in the background, copy, share, save. */
  boolean longPress(SafariTab t,WebView.HitTestResult hit,float x,float y){
    if(hit==null||t!=active())return false;int type=hit.getType();String extra=hit.getExtra();
    Rect hr=SafariViews.rectIn(holder,overlay);Rect anchor=new Rect(hr.left+(int)x-dp(20),hr.top+(int)y-dp(10),hr.left+(int)x+dp(20),hr.top+(int)y+dp(10));
    if(type==WebView.HitTestResult.SRC_ANCHOR_TYPE&&extra!=null){linkMenu(extra,null,anchor);return true;}
    if(type==WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE){
      Handler hh=new Handler(Looper.getMainLooper(),m->{String link=m.getData().getString("url");linkMenu(link,extra,anchor);return true;});
      try{t.web.requestFocusNodeHref(hh.obtainMessage());}catch(Exception e){linkMenu(null,extra,anchor);}return true;}
    if(type==WebView.HitTestResult.IMAGE_TYPE&&extra!=null){linkMenu(null,extra,anchor);return true;}
    return false;
  }
  void linkMenu(String link,String image,Rect anchor){
    ArrayList<SafariViews.Item> it=new ArrayList<>();Haptics.pick(holder);
    if(link!=null&&SafariStore.web(link)){
      it.add(new SafariViews.Item(SafariStore.stripScheme(link),null,null).off(true));
      it.add(new SafariViews.Item("Open in New Tab","newtab",()->openInNewTab(link,false)));
      it.add(new SafariViews.Item("Open in Background","tabs",()->openInNewTab(link,true)));
      it.add(new SafariViews.Item("Copy Link","copy",()->copy(link)));
      it.add(new SafariViews.Item("Share…","share",()->share(link,null)));
      if(!store.isBookmarked(link))it.add(new SafariViews.Item("Add to Favorites","star",()->{store.addBookmark(link,null);hudAdded();}));
    }
    if(image!=null&&SafariStore.web(image)){
      if(!it.isEmpty())it.add(SafariViews.Item.divider());
      SafariTab t=active();
      it.add(new SafariViews.Item("Save Image","download",()->download(t,image,t!=null&&t.web!=null?t.web.getSettings().getUserAgentString():null,null,null,-1)));
      it.add(new SafariViews.Item("Open Image in New Tab","photo",()->openInNewTab(image,false)));
      it.add(new SafariViews.Item("Copy Image Address","copy",()->copy(image)));
    }
    if(it.isEmpty())return;menu(anchor,it,false);
  }

  // ===============================================================================================================
  // Settings helpers
  void applyPopupSetting(){for(SafariTab t:tabs)if(t.web!=null)t.web.getSettings().setJavaScriptCanOpenWindowsAutomatically(!store.blockPopups());}
  boolean isDefaultBrowser(){try{RoleManager rm=getSystemService(RoleManager.class);return rm!=null&&rm.isRoleAvailable(RoleManager.ROLE_BROWSER)&&rm.isRoleHeld(RoleManager.ROLE_BROWSER);}catch(Exception e){return false;}}
  void requestDefaultBrowser(){
    try{RoleManager rm=getSystemService(RoleManager.class);if(rm!=null&&rm.isRoleAvailable(RoleManager.ROLE_BROWSER)&&!rm.isRoleHeld(RoleManager.ROLE_BROWSER)){startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER),REQ_ROLE);return;}}catch(Exception ignored){}
    try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));}catch(Exception e){hud("Open Settings › Apps › Default apps.",null);}
  }
  void clearWebsiteData(boolean announce){
    CookieManager.getInstance().removeAllCookies(null);CookieManager.getInstance().flush();WebStorage.getInstance().deleteAllData();GeolocationPermissions.getInstance().clearAll();
    try{WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();}catch(Exception ignored){}
    for(SafariTab t:tabs)if(t.web!=null)t.web.clearCache(true);geoDecisions.clear();
    if(announce)hud("History and Data Cleared","check");
  }
  /** Erases everything Private Browsing stored in its own WebView profile. */
  void wipePrivate(){
    if(!privateMode)return;
    try{CookieManager.getInstance().removeAllCookies(null);CookieManager.getInstance().flush();WebStorage.getInstance().deleteAllData();GeolocationPermissions.getInstance().clearAll();WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();}catch(Exception ignored){}
    for(SafariTab t:tabs)if(t.web!=null)t.web.clearCache(true);
    geoDecisions.clear();store.icons.evictAll();
  }
}
