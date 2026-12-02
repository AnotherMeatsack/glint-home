package dev.glint.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * Photos: the phone's own pictures and videos, shaped after iPhone's Photos (iOS 26). Two tabs in a floating glass bar:
 * Library (one grid, newest at the bottom, pinch between Years, Months and 9/5/3 columns) and Collections (pinned smart
 * albums and the phone's albums, which push onto a stack with the iPhone back swipe). Tapping a photo grows it into the
 * viewer ({@link PhotosViewer}). Reads MediaStore only; favourites are kept on this phone; deleting always goes through
 * the system's confirmation (MediaStore.createDeleteRequest).
 *
 * Launch with {@code new Intent(ctx, PhotosActivity.class)}. No extras.
 */
public class PhotosActivity extends Activity {
  static Intent intent(Context c){return new Intent(c,PhotosActivity.class);}
  static final int REQ_ACCESS=51,REQ_DELETE=52;

  FrameLayout root,stage,overlay;PhotosUi.TabBar tabs;PhotosStore store;
  PhotosPages.Library library;final ArrayList<PhotosPages.Page> stack=new ArrayList<>();int tab;
  PhotosPages.Permission permission;PhotosViewer viewer;PhotosUi.Sheet sheet;
  int insetTop,insetBottom,access=-1;float d;Spring nav;PhotosPages.Page navTop,navBelow;boolean navBusy,built;
  Runnable deleteDone;long deleteId;

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);PhotosUi.theme(this);StudioMotion.activity(this);d=getResources().getDisplayMetrics().density;store=PhotosStore.get(this);
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    w.setBackgroundDrawable(new ColorDrawable(PhotosUi.BG));
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    root=new FrameLayout(this);root.setBackgroundColor(PhotosUi.BG);
    stage=new FrameLayout(this);root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
    overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    setContentView(root);
    root.setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      if(s.top!=insetTop||s.bottom!=insetBottom){insetTop=s.top;insetBottom=s.bottom;applyInsets();}
      return WindowInsets.CONSUMED;
    });
    appearance();
    nav=new Spring(stage,1,this::applyNav,0.0012f);
    access=access();
    if(access==0)showPermission();else build();
  }

  @Override protected void onResume(){super.onResume();recheck();if(built&&store.loaded&&System.currentTimeMillis()-store.loadedAt>60_000L)store.load();}
  @Override protected void onPause(){if(viewer!=null)viewer.pause();super.onPause();}
  @Override protected void onDestroy(){
    if(viewer!=null)viewer.dispose();if(library!=null)library.onRemoved();for(PhotosPages.Page p:stack)p.onRemoved();super.onDestroy();
  }

  int dp(float v){return Math.round(v*d);}
  void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
  void invalidateTabs(){if(tabs!=null)tabs.invalidate();}

  void applyInsets(){
    if(library!=null)library.insets(insetTop,insetBottom);
    for(PhotosPages.Page p:stack)p.insets(insetTop,insetBottom);
    if(tabs!=null){FrameLayout.LayoutParams tl=(FrameLayout.LayoutParams)tabs.getLayoutParams();tl.bottomMargin=insetBottom+dp(12);tabs.setLayoutParams(tl);}
    if(viewer!=null)viewer.insets(insetTop,insetBottom);
    if(sheet!=null)sheet.insets(insetBottom);
    if(permission!=null)permission.setPadding(0,insetTop,0,insetBottom);
  }

  // -------------------------------------------------------------------------------------------------------------
  // Access
  static String[] perms(){
    if(Build.VERSION.SDK_INT>=34)return new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
    if(Build.VERSION.SDK_INT>=33)return new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO};
    return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
  }
  boolean has(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
  /** 2 = all photos and videos, 1 = only the ones the person selected, 0 = none. */
  int access(){
    if(Build.VERSION.SDK_INT>=33){
      if(has(Manifest.permission.READ_MEDIA_IMAGES)||has(Manifest.permission.READ_MEDIA_VIDEO))return 2;
      if(Build.VERSION.SDK_INT>=34&&has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))return 1;
      return 0;
    }
    return has(Manifest.permission.READ_EXTERNAL_STORAGE)?2:0;
  }
  boolean needsSettings(){return getSharedPreferences("photos",0).getBoolean("asked",false)&&!shouldShowRequestPermissionRationale(perms()[0]);}
  void askAccess(){
    if(needsSettings()){try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));}catch(Exception e){toast("Settings couldn't be opened.");}return;}
    getSharedPreferences("photos",0).edit().putBoolean("asked",true).apply();requestPermissions(perms(),REQ_ACCESS);
  }
  /** Partial access: Android shows its picker again so more (or fewer) photos can be chosen. */
  void manageAccess(){requestPermissions(perms(),REQ_ACCESS);}
  @Override public void onRequestPermissionsResult(int code,String[] p,int[] r){super.onRequestPermissionsResult(code,p,r);if(code==REQ_ACCESS){recheck();if(built)store.load();}}
  void recheck(){
    int na=access();boolean changed=na!=access;access=na;
    if(na==0){if(built){recreate();return;}if(permission==null)showPermission();else permission.refresh();return;}
    if(!built){build();return;}
    if(changed){store.load();if(library!=null)library.photosChanged();}
  }
  void showPermission(){if(permission!=null)return;permission=new PhotosPages.Permission(this);root.addView(permission,new FrameLayout.LayoutParams(-1,-1));permission.setPadding(0,insetTop,0,insetBottom);}

  // -------------------------------------------------------------------------------------------------------------
  // Tabs and the Collections stack
  void build(){
    if(built)return;built=true;
    if(permission!=null){root.removeView(permission);permission=null;}
    tabs=new PhotosUi.TabBar(this,null,new String[]{"Library","Collections"},new String[]{"library","collections"});
    library=new PhotosPages.Library(this);stage.addView(library,new FrameLayout.LayoutParams(-1,-1));
    PhotosPages.Collections col=new PhotosPages.Collections(this);stack.add(col);stage.addView(col,new FrameLayout.LayoutParams(-1,-1));col.setVisibility(View.GONE);
    tabs.listener=(i,again)->{if(again){if(i==1&&stack.size()>1)popToRoot();else{PhotosPages.Page p=currentPage();if(p!=null)p.scrollToTop();}}else setTab(i,true);};
    root.addView(tabs,1,new FrameLayout.LayoutParams(dp(236),dp(62),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
    root.setClipChildren(false);   // the tab bar's glass bubble stands out over its edges
    setTab(Math.max(0,Math.min(1,getSharedPreferences("photos",0).getInt("tab",0))),false);
    applyInsets();root.requestApplyInsets();
    store.start();
  }
  PhotosPages.Page top(){return stack.isEmpty()?null:stack.get(stack.size()-1);}
  PhotosPages.Page currentPage(){return tab==0?library:top();}
  void setTab(int i,boolean animate){
    tab=i;library.setVisibility(i==0?View.VISIBLE:View.GONE);
    for(int k=0;k<stack.size();k++)stack.get(k).setVisibility(i==1&&k==stack.size()-1?View.VISIBLE:View.GONE);
    tabs.select(i,animate);PhotosPages.Page p=currentPage();tabs.setSource(p==null?null:p.blurSource());
    getSharedPreferences("photos",0).edit().putInt("tab",i).apply();
    if(animate&&p!=null&&StudioMotion.enabled(this)){p.setAlpha(0.55f);Spring.to(p,Spring.ALPHA,1f,Spring.SNAPPY);}
  }
  void push(PhotosPages.Page p){
    if(navBusy&&nav.running)nav.snap(nav.target);
    PhotosPages.Page below=top();stack.add(p);stage.addView(p,new FrameLayout.LayoutParams(-1,-1));p.insets(insetTop,insetBottom);
    navTop=p;navBelow=below;navBusy=true;p.setVisibility(View.VISIBLE);
    nav.snapQuiet(0);applyNav(0);
    nav.tune(new float[]{0.42f,1f}).to(1,()->{navBusy=false;if(top()==p&&below!=null)below.setVisibility(View.INVISIBLE);});
    tabs.setSource(p.blurSource());p.onShown();
  }
  void pop(){
    if(stack.size()<2)return;PhotosPages.Page t=top(),b=stack.get(stack.size()-2);navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);navBusy=true;
    nav.snapQuiet(1);nav.tune(new float[]{0.36f,1f}).to(0,()->finishPop(t,b));
  }
  void finishPop(PhotosPages.Page t,PhotosPages.Page b){navBusy=false;stack.remove(t);stage.removeView(t);t.onRemoved();b.setTranslationX(0);b.covered(0);tabs.setSource(b.blurSource());b.onShown();}
  void popToRoot(){while(stack.size()>2){PhotosPages.Page p=stack.remove(stack.size()-2);stage.removeView(p);p.onRemoved();}pop();}
  void applyNav(float t){
    if(navTop==null)return;float w=stage.getWidth();
    navTop.setTranslationX((1-t)*w);navTop.setTranslationZ(dp(2));
    if(navBelow!=null){navBelow.setTranslationX(-0.3f*w*t);navBelow.covered(t);}
    invalidateTabs();
  }
  void backStart(){if(stack.size()<2)return;PhotosPages.Page t=top(),b=stack.get(stack.size()-2);nav.stop();navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);applyNav(nav.value);}
  void backDrag(float dx){float w=Math.max(1,stage.getWidth());nav.snapQuiet(1-Math.min(1,dx/w));}
  void backRelease(float vx){
    float w=Math.max(1,stage.getWidth());boolean commit=vx>500*d||(nav.value<0.55f&&vx>-250*d);PhotosPages.Page t=navTop,b=navBelow;
    nav.tune(new float[]{0.34f,1f}).fling(commit?0:1,-vx/w,commit?()->finishPop(t,b):()->{if(b!=null&&top()==t)b.setVisibility(View.INVISIBLE);});
    if(commit)Haptics.tick(stage);
  }

  @SuppressWarnings("deprecation")
  @Override public void onBackPressed(){
    if(sheet!=null){sheet.close();return;}
    if(viewer!=null){viewer.close();return;}
    if(built&&tab==1&&stack.size()>1){pop();return;}
    super.onBackPressed();
  }

  // -------------------------------------------------------------------------------------------------------------
  // Viewer and actions
  void openViewer(PhotosGrid g,List<PhotosStore.Item> items,int index){
    if(viewer!=null||items.isEmpty()||index<0||index>=items.size())return;
    PhotosViewer v=new PhotosViewer(this,g,items,index);viewer=v;overlay.addView(v,new FrameLayout.LayoutParams(-1,-1));v.insets(insetTop,insetBottom);
    v.post(()->{if(viewer!=v)return;RectF cell=v.toViewer(g.rectOf(index));v.open(cell);});
  }
  void viewerClosed(PhotosViewer v){if(v.getParent()!=null)overlay.removeView(v);v.dispose();if(viewer==v)viewer=null;statusBar(true);}

  /** Shows or hides the status bar (the viewer hides it with its chrome) and keeps its icons legible. */
  void statusBar(boolean show){
    WindowInsetsController c=getWindow().getInsetsController();if(c==null)return;
    if(show)c.show(WindowInsets.Type.statusBars());else{c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);c.hide(WindowInsets.Type.statusBars());}
    appearance();
  }
  void appearance(){
    WindowInsetsController c=getWindow().getInsetsController();if(c==null)return;
    boolean light=!PhotosUi.dark&&(viewer==null||viewer.chromeOn);int f=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    c.setSystemBarsAppearance(light?f:0,f);
  }

  void share(PhotosStore.Item it){
    Intent s=new Intent(Intent.ACTION_SEND);s.setType(it.mime.isEmpty()?(it.video?"video/*":"image/*"):it.mime);s.putExtra(Intent.EXTRA_STREAM,it.uri);
    s.setClipData(ClipData.newRawUri(null,it.uri));s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try{startActivity(Intent.createChooser(s,null));}catch(Exception e){toast("Sharing isn't available.");}
  }
  /** Deletion always goes through the system's own confirmation. */
  void delete(PhotosStore.Item it,Runnable done){
    try{
      PendingIntent pi=MediaStore.createDeleteRequest(getContentResolver(),Collections.singletonList(it.uri));
      deleteDone=done;deleteId=it.id;startIntentSenderForResult(pi.getIntentSender(),REQ_DELETE,null,0,0,0);
    }catch(Exception e){deleteDone=null;toast("This item can't be deleted.");}
  }
  @Override protected void onActivityResult(int code,int result,Intent data){
    super.onActivityResult(code,result,data);
    if(code==REQ_DELETE){Runnable r=deleteDone;deleteDone=null;if(result==RESULT_OK){store.removed(deleteId);if(r!=null)r.run();Haptics.confirm(root);}}
  }
  void info(PhotosStore.Item it){if(sheet!=null)return;PhotosInfo.show(this,it,viewer);}
}
