package dev.glint.launcher;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicReference;

/** First-install, upgrade and dismissal checks on a disposable emulator. Never changes system feedback. */
public final class NavigationSetupCheck extends Instrumentation {
  int checks;volatile HomeActivity home;volatile Intent settingsIntent;
  public void onCreate(Bundle b){super.onCreate(b);start();}
  void require(boolean condition,String why){checks++;if(!condition)throw new AssertionError(why);}
  void main(Runnable r){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{r.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new RuntimeException(error.get());}
  boolean text(View v,String match){if(v instanceof TextView&&((TextView)v).getText().toString().contains(match))return true;if(v instanceof android.view.ViewGroup)for(int i=0;i<((android.view.ViewGroup)v).getChildCount();i++)if(text(((android.view.ViewGroup)v).getChildAt(i),match))return true;return false;}
  void tap(View v,String label){if(v instanceof TextView&&((TextView)v).getText().toString().equals(label)){v.performClick();return;}if(v instanceof android.view.ViewGroup)for(int i=0;i<((android.view.ViewGroup)v).getChildCount();i++){View c=((android.view.ViewGroup)v).getChildAt(i);if(text(c,label)){tap(c,label);return;}}throw new AssertionError("Missing action "+label);}
  void capture(String name)throws Exception{android.graphics.Bitmap image=getUiAutomation().takeScreenshot();require(image!=null,"No setup screenshot");try(java.io.FileOutputStream f=new java.io.FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir(null),name))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,f);}image.recycle();}
  public void onStart(){Bundle out=new Bundle();try{
    require("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE),"Disposable emulator required");
    getTargetContext().getSharedPreferences("studio",0).edit().putBoolean("welcomed",true).commit();
    home=(HomeActivity)startActivitySync(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    for(int i=0;i<80&&!home.hasWindowFocus();i++)Thread.sleep(100);
    main(()->{
      home.closeAll(false);home.setEditing(false);home.resetLaunch();home.handler.removeCallbacks(home.offerSilentNavigation);
      require(NavigationSetup.shouldOffer(NavigationSetup.VIBRATES,false,true),"Existing user misses the update offer");
      require(!NavigationSetup.shouldOffer(NavigationSetup.VIBRATES,true,true),"Dismissed upgrade offer repeats");
      require(!NavigationSetup.shouldOffer(NavigationSetup.VIBRATES,false,false),"Fresh install gets duplicate upgrade popup");
      require(!NavigationSetup.shouldOffer(NavigationSetup.SILENT,false,true),"Already-silent phone is nagged");
      require(!NavigationSetup.shouldOffer(NavigationSetup.UNKNOWN,false,true),"Unknown state is treated as enabled");
      require(!NavigationSetup.shouldOffer(NavigationSetup.UNSUPPORTED,false,true),"Another phone brand gets Samsung setup");
      NavigationSetup.prefs(home).edit().clear().commit();
      Welcome.open(home,NavigationSetup.VIBRATES);Overlay.Sheet welcome=(Overlay.Sheet)home.open.get(home.open.size()-1);
      require(text(welcome,"Set up silent navigation"),"Fresh welcome has no setup action");require(NavigationSetup.prefs(home).getBoolean(NavigationSetup.SEEN,false),"Welcome does not count as the one-time offer");
    });Thread.sleep(700);capture("silent-navigation-welcome.png");
    main(()->{
      home.closeAll(false);NavigationSetup.prefs(home).edit().clear().commit();
      NavigationSetup.maybeOffer(home,NavigationSetup.VIBRATES);
      require(home.open.size()==1,"Upgrade offer was not displayed");Overlay dialog=home.open.get(0);
      require(text(dialog,"Navigation gestures → Off"),"Instructions omit the exact switch");require(text(dialog,"Home, Back and Recents"),"Phone-wide effect is undisclosed");
      require(text(dialog,"Open System vibration"),"No Android settings action");
      require(NavigationSetup.prefs(home).getBoolean(NavigationSetup.SEEN,false),"Upgrade offer is not persisted");
    });Thread.sleep(700);capture("silent-navigation-update.png");
    main(()->{
      tap(home.open.get(0),"Keep current feedback");home.closeAll(false);NavigationSetup.maybeOffer(home,NavigationSetup.VIBRATES);require(home.open.isEmpty(),"Keep current feedback causes another offer");
      require(!NavigationSetup.prefs(home).getBoolean(NavigationSetup.REVIEW,false),"Dismissing starts a settings change");
      NavigationSetup.prefs(home).edit().clear().commit();NavigationSetup.maybeOffer(home,NavigationSetup.SILENT);require(home.open.isEmpty(),"Silent device gets an offer");require(NavigationSetup.prefs(home).getBoolean(NavigationSetup.SEEN,false),"Silent status does not resolve setup");
      NavigationSetup.open(home,NavigationSetup.SILENT);require(text(home.open.get(0),"already")||text(home.open.get(0),"vibration is off"),"Silent status is not acknowledged");require(text(home.open.get(0),"Done"),"Verified silent card has no Done action");home.closeAll(false);
      NavigationSetup.prefs(home).edit().putBoolean(NavigationSetup.REVIEW,true).commit();NavigationSetup.resumed(home);require(!NavigationSetup.prefs(home).contains(NavigationSetup.REVIEW),"Returning from Android repeats the review forever");
      require(NavigationSetup.systemVibration().getComponent()!=null,"No direct Samsung route");
    });
    String before=android.provider.Settings.System.getString(getTargetContext().getContentResolver(),NavigationSetup.SETTING);
    ActivityMonitor monitor=new ActivityMonitor(){@Override public ActivityResult onStartActivity(Intent intent){if(android.provider.Settings.ACTION_SOUND_SETTINGS.equals(intent.getAction())||intent.getComponent()!=null&&"com.android.settings".equals(intent.getComponent().getPackageName()))settingsIntent=new Intent(intent);return null;}};addMonitor(monitor);
    main(()->{NavigationSetup.open(home,NavigationSetup.VIBRATES);tap(home.open.get(0),"Open System vibration");require(NavigationSetup.prefs(home).getBoolean(NavigationSetup.REVIEW,false),"Opening Android does not schedule verification");});
    for(int i=0;i<40&&home.resumed;i++)Thread.sleep(100);
    require(!home.resumed,"Android settings did not open");
    require(settingsIntent!=null,"No Android settings intent was sent");android.content.pm.ResolveInfo destination=getTargetContext().getPackageManager().resolveActivity(settingsIntent,0);require(destination!=null&&"com.android.settings".equals(destination.activityInfo.packageName),"Settings link resolves to the wrong app");removeMonitor(monitor);
    getTargetContext().startActivity(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));for(int i=0;i<60&&(!home.resumed||!home.hasWindowFocus());i++)Thread.sleep(100);require(home.resumed&&home.hasWindowFocus(),"Home did not regain focus after Android settings");
    require(!NavigationSetup.prefs(home).getBoolean(NavigationSetup.REVIEW,false),"Returning from Android fails to finish review");
    require(java.util.Objects.equals(before,android.provider.Settings.System.getString(getTargetContext().getContentResolver(),NavigationSetup.SETTING)),"Guide silently changed the system setting");
    out.putInt("checks",checks);out.putString("result","passed");
  }catch(Throwable t){out.putString("error",android.util.Log.getStackTraceString(t));}finally{if(home!=null)main(()->{home.closeAll(false);home.handler.removeCallbacks(home.offerSilentNavigation);NavigationSetup.prefs(home).edit().clear().commit();});}
  finish(out.containsKey("error")?0:-1,out);}
}
