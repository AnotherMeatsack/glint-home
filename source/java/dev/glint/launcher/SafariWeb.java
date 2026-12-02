package dev.glint.launcher;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Message;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.*;
import java.util.Locale;

/**
 * One tab's WebView with Safari's safe defaults (JavaScript on, mixed content blocked, third-party cookies off, Safe
 * Browsing on, no file:// or content:// access), no Android stretch overscroll, and a light iPhone rubber band at the
 * top and bottom of the page. Everything the page asks for is routed to {@link SafariActivity}.
 */
@SuppressLint("ViewConstructor")
final class SafariWeb extends WebView {
  final SafariActivity a;final SafariTab tab;final float d;
  private static String mobileUA,desktopUA;

  // Rubber band
  float raw,off,lastRawY,downX,downY,lastDy;boolean touching;long overTopAt,overBottomAt,bounceAt;Spring band;
  /** The last address this view was asked to show in its main frame (for telling page and subresource errors apart). */
  volatile String mainUrl;
  @Override public void loadUrl(String url){mainUrl=url;super.loadUrl(url);}
  // Scroll velocity estimate for fling bounces
  long lastScrollT;float scrollV;int scrollYNow;

  SafariWeb(SafariActivity a,SafariTab tab){
    super(a);this.a=a;this.tab=tab;d=getResources().getDisplayMetrics().density;
    setOverScrollMode(OVER_SCROLL_NEVER);setVerticalScrollBarEnabled(true);setHorizontalScrollBarEnabled(false);setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);
    // Before the first page paint, match the browser instead of flashing white in dark mode.
    // Once content is committed, use the normal white fallback for sites without their own background.
    setBackgroundColor(SafariViews.P.bg);
    WebSettings s=getSettings();
    s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
    s.setAllowFileAccess(false);s.setAllowContentAccess(false);
    try{s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);}catch(Throwable ignored){}
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    s.setSafeBrowsingEnabled(true);
    s.setSupportMultipleWindows(true);s.setJavaScriptCanOpenWindowsAutomatically(!a.store.blockPopups());
    s.setMediaPlaybackRequiresUserGesture(true);
    s.setSupportZoom(true);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);
    s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
    s.setGeolocationEnabled(true);
    s.setTextZoom(a.store.zoom(tab.url));
    if(a.privateMode){s.setCacheMode(WebSettings.LOAD_DEFAULT);try{s.setSaveFormData(false);}catch(Throwable ignored){}}
    userAgent(tab.desktop);
    CookieManager cm=CookieManager.getInstance();cm.setAcceptCookie(true);cm.setAcceptThirdPartyCookies(this,false);
    setWebViewClient(new Client());setWebChromeClient(new Chrome());
    setDownloadListener((url,ua,disposition,mime,length)->a.download(tab,url,ua,disposition,mime,length));
    setOnLongClickListener(v->a.longPress(tab,getHitTestResult(),downX,downY));
    band=new Spring(this,0,v->setTranslationY(v),0.3f).tune(new float[]{0.46f,1f});
  }

  /** A normal mobile Chrome-style agent (without the embedded-WebView markers), or a desktop one. */
  void userAgent(boolean desktop){
    if(mobileUA==null){
      String def;try{def=WebSettings.getDefaultUserAgent(getContext());}catch(Exception e){def=getSettings().getUserAgentString();}
      String m=def.replace("; wv)",")").replaceAll(" Build/[^;)]+","").replace("Version/4.0 ","");mobileUA=m;
      java.util.regex.Matcher x=java.util.regex.Pattern.compile("Chrome/([\\d.]+)").matcher(def);String ver=x.find()?x.group(1):"130.0.0.0";
      desktopUA="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+ver+" Safari/537.36";
    }
    getSettings().setUserAgentString(desktop?desktopUA:mobileUA);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Rubber band. The page reports unconsumed scroll at an edge through onOverScrolled (clamped); while the finger
  // keeps pulling past that edge the whole page follows it with iOS's resistance, then springs back on release.
  float rubber(float x){float dd=Math.max(1,getHeight()*0.5f);float ax=Math.abs(x);return Math.signum(x)*(1-1/(ax*0.55f/dd+1))*dd;}
  float unrubber(float y){float dd=Math.max(1,getHeight()*0.5f);float ay=Math.min(Math.abs(y),dd*0.999f);return Math.signum(y)*(dd/(1-ay/dd)-dd)/0.55f;}

  @Override public boolean dispatchTouchEvent(MotionEvent e){
    int act=e.getActionMasked();
    if(act==MotionEvent.ACTION_DOWN){
      touching=true;downX=e.getX();downY=e.getY();lastRawY=e.getRawY();off=0;
      if(band.running){band.stop();raw=unrubber(getTranslationY());}else raw=0;
      a.webTouched(tab);
    }else if(act==MotionEvent.ACTION_MOVE&&e.getPointerCount()==1){
      float dy=e.getRawY()-lastRawY;lastRawY=e.getRawY();lastDy=dy;long now=SystemClock.uptimeMillis();
      if(raw>0&&dy<0){float take=Math.min(-dy,raw);raw-=take;off+=take;applyBand();}
      else if(raw<0&&dy>0){float take=Math.min(dy,-raw);raw+=take;off-=take;applyBand();}
      else if(dy>0&&(raw>0||now-overTopAt<120)&&!canScrollVertically(-1)){raw+=dy;off+=dy;applyBand();}
      else if(dy<0&&(raw<0||now-overBottomAt<120)&&!canScrollVertically(1)){raw+=dy;off+=dy;applyBand();}
    }else if(act==MotionEvent.ACTION_POINTER_DOWN&&raw!=0){release();}
    // The page sees the finger where it would be without the band, so pulling never scrolls it backwards.
    float shift=getTranslationY()-off;
    e.offsetLocation(0,shift);
    boolean r=super.dispatchTouchEvent(e);
    e.offsetLocation(0,-shift);
    if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){touching=false;release();}
    return r;
  }
  void applyBand(){if(!StudioMotion.enabled(getContext())){raw=0;return;}band.snapQuiet(rubber(raw));}
  void release(){if(raw!=0||getTranslationY()!=0){raw=0;band.snapQuiet(getTranslationY());band.tune(new float[]{0.46f,1f}).to(0);}}

  @Override protected void onOverScrolled(int sx,int sy,boolean cx,boolean cy){
    super.onOverScrolled(sx,sy,cx,cy);
    if(!cy)return;long now=SystemClock.uptimeMillis();boolean top=!canScrollVertically(-1);
    if(touching){if(lastDy>0)overTopAt=now;else if(lastDy<0)overBottomAt=now;return;}
    // A fling hit the edge: a small bounce proportional to how fast the page was moving.
    if(now-bounceAt<450||!StudioMotion.enabled(getContext()))return;bounceAt=now;
    float v=Math.max(-5200*d/3,Math.min(5200*d/3,-scrollV));if(Math.abs(v)<220*d/3)return;
    if(top&&v<0||!top&&v>0)return;
    band.snapQuiet(getTranslationY());band.tune(new float[]{0.5f,1f}).fling(0,v*0.55f,null);
  }
  @Override protected void onScrollChanged(int l,int t,int ol,int ot){
    super.onScrollChanged(l,t,ol,ot);long now=SystemClock.uptimeMillis();long dt=now-lastScrollT;
    if(dt>0&&dt<100){float inst=(t-ot)*1000f/dt;scrollV=scrollV*0.4f+inst*0.6f;}else scrollV=0;lastScrollT=now;scrollYNow=t;
    a.webScrolled(tab,t,t-ot,touching);
  }

  // ---------------------------------------------------------------------------------------------------------------
  final class Client extends WebViewClient {
    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
      Uri u=r.getUrl();String url=u.toString();String scheme=u.getScheme()==null?"":u.getScheme().toLowerCase(Locale.ROOT);
      if(scheme.equals("https")){if(r.isForMainFrame())mainUrl=url;return a.navigating(tab,url,r.isForMainFrame(),r.hasGesture());}
      if(scheme.equals("http")){if(r.isForMainFrame()){a.snapshotPage(tab);v.loadUrl(SafariStore.upgrade(url));return true;}return false;}
      if(scheme.equals("about")||scheme.equals("data")||scheme.equals("blob")||scheme.equals("javascript"))return false;
      if(scheme.equals("file")||scheme.equals("content"))return true;
      a.openExternal(tab,url,r.hasGesture());return true;
    }
    @Override public void onPageStarted(WebView v,String url,Bitmap icon){mainUrl=url;tab.blocked.set(0);tab.blockedSites.clear();a.pageStarted(tab,url);}
    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
      if(r.isForMainFrame()||!a.store.blockTrackers())return null;String host=r.getUrl().getHost();
      if(!SafariBlock.block(host,SafariStore.host(mainUrl)))return null;
      tab.blocked.incrementAndGet();tab.blockedSites.add(SafariBlock.site(host));
      return new WebResourceResponse("text/plain","utf-8",403,"Blocked",new java.util.HashMap<>(),new java.io.ByteArrayInputStream(new byte[0]));
    }
    @Override public void onPageFinished(WebView v,String url){a.pageFinished(tab,url);}
    @Override public void onPageCommitVisible(WebView v,String url){v.setBackgroundColor(0xFFFFFFFF);a.pageVisible(tab,url);}
    @Override public void doUpdateVisitedHistory(WebView v,String url,boolean reload){a.visited(tab,url,reload);}
    @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError err){if(r.isForMainFrame())a.pageError(tab,r.getUrl().toString(),err.getErrorCode(),String.valueOf(err.getDescription()));}
    @Override public void onReceivedSslError(WebView v,SslErrorHandler h,SslError err){
      // Never proceed past a certificate error. Only a failure of the page itself shows the warning page.
      h.cancel();String u=err.getUrl();String main=mainUrl!=null?mainUrl:v.getUrl();
      if(u!=null&&main!=null&&SafariStore.host(u).equals(SafariStore.host(main)))a.pageError(tab,u,-11,"ssl");
    }
    @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){a.rendererGone(tab,SafariWeb.this);return true;}
  }

  final class Chrome extends WebChromeClient {
    @Override public void onProgressChanged(WebView v,int p){a.progress(tab,p);}
    @Override public void onReceivedTitle(WebView v,String t){a.titled(tab,t);}
    @Override public void onReceivedIcon(WebView v,Bitmap icon){a.iconed(tab,icon);}
    @Override public boolean onCreateWindow(WebView v,boolean dialog,boolean gesture,Message result){return a.newWindow(tab,gesture,result);}
    @Override public void onCloseWindow(WebView w){a.closeWindow(tab);}
    @Override public void onGeolocationPermissionsShowPrompt(String origin,GeolocationPermissions.Callback cb){a.geolocation(tab,origin,cb);}
    @Override public void onPermissionRequest(PermissionRequest r){a.mediaPermission(tab,r);}
    @Override public void onPermissionRequestCanceled(PermissionRequest r){a.mediaPermissionCancelled(r);}
    @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> cb,FileChooserParams params){return a.chooseFile(cb,params);}
    @Override public void onShowCustomView(View view,CustomViewCallback cb){a.enterFullscreen(view,cb);}
    @Override public void onHideCustomView(){a.exitFullscreen();}
    @Override public boolean onJsAlert(WebView v,String url,String message,JsResult r){return a.jsDialog(tab,url,message,r,false);}
    @Override public boolean onJsConfirm(WebView v,String url,String message,JsResult r){return a.jsDialog(tab,url,message,r,true);}
    @Override public Bitmap getDefaultVideoPoster(){return Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);}
  }
}
