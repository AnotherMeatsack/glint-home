package dev.glint.launcher;
import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.concurrent.*;
/** A deliberately opened update screen; Home gestures never show update popups. */
public final class UpdateActivity extends Activity {
 final ExecutorService worker=Executors.newSingleThreadExecutor();TextView status,detail;Button action;GlintUpdater.Release release;File ready;boolean busy;
 protected void onCreate(Bundle state){super.onCreate(state);StudioMotion.activity(this);getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(0xFF0D0E12);LinearLayout body=Today.column(this);int p=Glint.dp(this,24);body.setPadding(p,p,p,p);scroll.addView(body);setContentView(scroll);
  Button back=new Button(this);back.setText("Back");back.setOnClickListener(v->finish());body.addView(back,new LinearLayout.LayoutParams(-2,-2));
  TextView title=Glint.text(this,"Glint updates",30,700,Glint.INK);title.setPadding(0,p,0,p/2);body.addView(title);body.addView(Glint.text(this,"Installed · "+GlintUpdater.version(this)+(Edition.PERSONAL?" · Personal":""),14,500,Glint.INK3));
  status=Glint.text(this,"Checking for updates…",20,600,Glint.INK);status.setPadding(0,p,0,p/2);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status);
  detail=Glint.text(this,Edition.PERSONAL?"Private updates from your Mac. Android will ask before installing.":"Updates from GitHub Releases. Android will ask before installing.",15,450,Glint.INK2);detail.setLineSpacing(0,1.15f);body.addView(detail);
  action=new Button(this);action.setText("Check again");LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=p;body.addView(action,lp);action.setOnClickListener(v->{if(ready!=null)install();else if(release!=null)download();else check();});check();
 }
 void ui(Runnable run){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())run.run();});}
 void check(){if(busy)return;busy=true;action.setEnabled(false);status.setText("Checking for updates…");worker.execute(()->{try{GlintUpdater.Release found=GlintUpdater.check(this);long installed=GlintUpdater.installed(this).getLongVersionCode();ui(()->{busy=false;action.setEnabled(true);if(found.code<=installed){release=null;status.setText("You’re up to date");action.setText("Check again");}else{release=found;status.setText("Glint "+found.name+" is available");detail.setText("Download the signed update, then confirm it in Android. Your layout and app data stay in place.");action.setText("Download update");}});}catch(Exception e){ui(()->fail(e));}});}
 void fail(Exception error){busy=false;action.setEnabled(true);status.setText("Couldn’t complete the update");detail.setText(error.getMessage()==null?"Check your connection and try again.":error.getMessage());action.setText(ready!=null?"Install update":release!=null?"Retry download":"Try again");}
 void download(){if(busy||release==null)return;busy=true;action.setEnabled(false);status.setText("Downloading Glint "+release.name+"…");GlintUpdater.Release selected=release;worker.execute(()->{try{File file=GlintUpdater.download(this,selected,(done,total)->ui(()->status.setText("Downloading… "+(done*100/total)+"%")));ui(()->{ready=file;busy=false;action.setEnabled(true);status.setText("Update ready");detail.setText("The package, signing key and download were verified. Android will confirm installation.");action.setText("Install update");});}catch(Exception e){ui(()->fail(e));}});}
 void install(){if(ready==null||release==null||busy)return;busy=true;action.setEnabled(false);worker.execute(()->{try{GlintUpdater.validate(this,ready,release);ui(()->{busy=false;action.setEnabled(true);if(!getPackageManager().canRequestPackageInstalls()){status.setText("Allow Glint to install its updates");detail.setText("Enable “Allow from this source” on Android’s next screen, then return here and tap Install update.");try{startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(Exception e){fail(e);}return;}try{startActivity(GlintUpdater.installer(this));}catch(Exception e){fail(e);}});}catch(Exception e){ui(()->{ready=null;fail(e);});}});}
 protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
