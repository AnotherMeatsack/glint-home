package dev.glint.launcher;

import android.content.*;
import android.os.Build;
import android.provider.Settings;
import android.widget.*;

/** Device-specific guidance for Samsung's navigation vibration, owned by Android Settings. */
final class NavigationSetup {
  private NavigationSetup(){}
  static final int UNSUPPORTED=-2,UNKNOWN=-1,SILENT=0,VIBRATES=1;
  static final String PREFS="navigation_setup",SEEN="silent_navigation_v1_seen",REVIEW="review_on_return";
  static final String SETTING="navigation_gestures_vibrate";

  static int state(Context c){
    if(!"samsung".equalsIgnoreCase(Build.MANUFACTURER))return UNSUPPORTED;
    try{String value=Settings.System.getString(c.getContentResolver(),SETTING);return "0".equals(value)?SILENT:"1".equals(value)?VIBRATES:UNKNOWN;}catch(RuntimeException e){return UNKNOWN;}
  }
  static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,0);}
  static String summary(Context c){int value=state(c);return value==SILENT?"Silent":value==VIBRATES?"Vibrates":"Review in Android";}
  static boolean shouldOffer(int value,boolean seen,boolean welcomed){return value==VIBRATES&&!seen&&welcomed;}

  static void resumed(HomeActivity h){
    SharedPreferences p=prefs(h);
    if(p.getBoolean(REVIEW,false)){
      p.edit().remove(REVIEW).apply();
      int value=state(h);
      if(value==SILENT)h.toast("Navigation gestures are now silent");
      else if(value==VIBRATES)h.toast("Navigation gesture vibration is still on");
    }
    schedule(h);
  }
  static void schedule(HomeActivity h){h.handler.removeCallbacks(h.offerSilentNavigation);h.handler.postDelayed(h.offerSilentNavigation,600);}
  static void maybeOffer(HomeActivity h){maybeOffer(h,state(h));}
  static void maybeOffer(HomeActivity h,int value){
    SharedPreferences p=prefs(h);
    if(value==SILENT){p.edit().putBoolean(SEEN,true).apply();return;}
    if(!shouldOffer(value,p.getBoolean(SEEN,false),h.prefs.getBoolean("welcomed",false)))return;
    if(!h.resumed||!h.hasWindowFocus()||h.locked()||!h.open.isEmpty()||h.editingHome||h.launched||h.revealPending||h.homeDrag.active()||h.pager.moving())return;
    open(h,value);
  }

  static void addWelcome(HomeActivity h,Overlay.Sheet welcome){addWelcome(h,welcome,state(h));}
  static void addWelcome(HomeActivity h,Overlay.Sheet welcome,int value){
    if(value==UNSUPPORTED)return;
    prefs(h).edit().putBoolean(SEEN,true).apply();
    Welcome.paragraph(h,welcome,value==SILENT?"Navigation gestures are already silent on this phone.":"For a silent return Home, switch off Samsung’s Navigation gestures vibration. You can review it now or later in Glint settings.");
    Welcome.action(h,welcome,Today.pill(h,value==SILENT?"Navigation feedback · Silent":"Set up silent navigation",null,()->{welcome.close();h.handler.postDelayed(()->open(h,state(h)),240);}));
  }

  static void open(HomeActivity h){open(h,state(h));}
  static void open(HomeActivity h,int value){
    prefs(h).edit().putBoolean(SEEN,true).apply();
    Overlay.Sheet s=new Overlay.Sheet(h,"Silent navigation");
    if(value==SILENT){
      Welcome.paragraph(h,s,"Navigation gesture vibration is off on this phone. Glint’s app opening and return to Home are silent.");
      Welcome.action(h,s,Today.primary(h,"Done",false,s::close));
      Welcome.action(h,s,Today.pill(h,"Open System vibration",null,()->{s.close();openAndroid(h);}));
    }else{
      Welcome.paragraph(h,s,"Samsung can add a vibration when you return Home. For silent navigation, turn off Navigation gestures in Android’s System vibration settings.");
      Welcome.paragraph(h,s,"This changes Home, Back and Recents gesture feedback across the phone. Other touch feedback has its own controls.");
      Welcome.paragraph(h,s,"Sounds and vibration → System vibration → Navigation gestures → Off");
      Welcome.action(h,s,Today.primary(h,"Open System vibration",false,()->{s.close();openAndroid(h);}));
      Welcome.action(h,s,Today.pill(h,"Keep current feedback",null,s::close));
    }
    h.show(s);
  }

  static Intent systemVibration(){return new Intent().setComponent(new ComponentName("com.android.settings","com.android.settings.Settings$VibrationSystemIntensitySettingsActivity"));}
  static void openAndroid(HomeActivity h){
    prefs(h).edit().putBoolean(REVIEW,true).apply();
    try{h.startActivity(systemVibration());return;}catch(ActivityNotFoundException|SecurityException unavailable){}
    try{h.startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS));return;}catch(ActivityNotFoundException|SecurityException unavailable){}
    prefs(h).edit().remove(REVIEW).apply();h.toast("Open Android Settings → Sounds and vibration → System vibration");
  }
}
