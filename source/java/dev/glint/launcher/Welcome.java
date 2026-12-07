package dev.glint.launcher;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** A preview on first launch. Optional connections remain available in Glint settings. */
final class Welcome {
  private Welcome(){}
  static final int ROLE_REQUEST=41,PERMS=42;

  static boolean needed(HomeActivity h){
    SharedPreferences p=h.getSharedPreferences("studio",0);
    if(p.getBoolean("welcomed",false))return false;
    if(p.contains(HomePins.KEY)&&Edition.PERSONAL){p.edit().putBoolean("welcomed",true).apply();return false;}
    return true;
  }

  static void open(HomeActivity h){open(h,NavigationSetup.state(h));}
  static void open(HomeActivity h,int navigationState){
    Overlay.Sheet s=new Overlay.Sheet(h,"Welcome to Glint");
    paragraph(h,s,"Pull down below the widgets to find an app. Swipe up or down along the dots to change widgets. Scroll inside a list to read it.");
    paragraph(h,s,"Hold an app and slide it to move it. Keep holding and tap other apps with a second finger to carry them together. Pause at either side to turn the page.");
    paragraph(h,s,"Touch and drag slowly anywhere on Home, the widget wall or the App Library: a drop of liquid glass follows your finger and bends everything under it. Hover the S Pen to carry it with the pen. You can turn it off in Glint settings.");
    NavigationSetup.addWelcome(h,s,navigationState);
    action(h,s,Today.primary(h,"Try app search",false,()->{s.close();h.openSearch(true);}));
    if(!isHome(h))action(h,s,Today.pill(h,"Set as home screen",null,()->{s.close();requestHome(h);}));
    paragraph(h,s,isHome(h)?"Hold an empty spot and tap Settings to change your home app.":"You can try Glint with your current home screen still set as the default.");
    h.show(s);
    h.prefs.edit().putBoolean("welcomed",true).remove("welcome_open").apply();
  }

  static void paragraph(HomeActivity h,Overlay.Sheet s,String text){
    TextView t=Glint.text(h,text,15,450,Glint.INK2);
    t.setLineSpacing(0,1.1f);t.setPadding(0,Glint.dp(h,7),0,Glint.dp(h,7));s.content.addView(t);
  }

  static void action(HomeActivity h,Overlay.Sheet s,TextView button){
    button.setMinimumHeight(Glint.dp(h,48));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.topMargin=Glint.dp(h,6);s.content.addView(button,lp);
  }

  static void requestHome(HomeActivity h){
    RoleManager rm=h.getSystemService(RoleManager.class);
    try{
      if(rm!=null&&rm.isRoleAvailable(RoleManager.ROLE_HOME)){
        h.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME),ROLE_REQUEST);return;
      }
    }catch(ActivityNotFoundException ignored){}
    chooseHome(h);
  }

  static void chooseHome(HomeActivity h){
    try{h.startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));}
    catch(ActivityNotFoundException unavailable){h.toast("Open Android Settings and search for Default home app");}
  }

  static void connections(HomeActivity h){
    Overlay.Sheet s=new Overlay.Sheet(h,"Optional features");
    row(h,s,"Live notifications","Show notifications in the Live panel, widgets and badges.",h.hub.accessGranted(),h::openNotificationAccess);
    row(h,s,"Your calendar","Show upcoming events from calendars on this phone.",granted(h,Manifest.permission.READ_CALENDAR),h::requestCalendar);
    row(h,s,"Local weather","Send an approximate location to Open-Meteo for your forecast.",granted(h,Manifest.permission.ACCESS_COARSE_LOCATION),()->h.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION},PERMS));
    row(h,s,"Screen Time","Use on-device app activity for suggestions and Screen Time.",usage(h),()->{try{h.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,Uri.parse("package:"+h.getPackageName())));}catch(ActivityNotFoundException e){h.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}});
    row(h,s,"Live panel in other apps","Use Android Accessibility to place the island over other apps.",EdgeService.enabled(h),()->h.startActivity(EdgeService.settingsIntent()));
    row(h,s,"Daylight wallpaper","Use Glint’s light and weather on your wallpaper.",DaylightView.liveWallpaperActive(h),h::setLiveWallpaper);
    h.show(s);
  }

  static void row(HomeActivity h,Overlay.Sheet s,String title,String detail,boolean done,Runnable go){
    LinearLayout r=s.row();r.setMinimumHeight(Glint.dp(h,58));r.setPadding(0,Glint.dp(h,6),0,Glint.dp(h,6));
    LinearLayout w=Today.column(h);
    w.addView(Glint.text(h,title,16,560,Glint.INK));
    TextView d=Glint.text(h,detail,13,430,Glint.INK2);d.setPadding(0,Glint.dp(h,2),Glint.dp(h,8),0);w.addView(d);
    r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
    ImageView icon=new ImageView(h);icon.setImageDrawable(Glyphs.make(h,done?"check":"chevron",done?Glint.LIVE:Glint.INK2));
    r.addView(icon,new LinearLayout.LayoutParams(Glint.dp(h,22),Glint.dp(h,22)));
    r.setContentDescription(title+". "+detail+(done?" Enabled.":" Set up."));
    if(!done)r.setOnClickListener(v->{s.close();go.run();});
    s.content.addView(r);
  }

  static boolean isHome(Context c){RoleManager rm=c.getSystemService(RoleManager.class);return rm!=null&&rm.isRoleHeld(RoleManager.ROLE_HOME);}
  static boolean granted(Context c,String p){return c.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
  static boolean usage(Context c){
    try{AppOpsManager ops=c.getSystemService(AppOpsManager.class);return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),c.getPackageName())==AppOpsManager.MODE_ALLOWED;}catch(Exception e){return false;}
  }
}
