package dev.glint.launcher;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;

/**
 * The one way to turn on Now Playing, shared by every edition. Android only shows an app what's playing through
 * notification access, and on Android 13+ an app installed from a file has that switch greyed out until App info ›
 * ⋮ › Allow restricted settings. Cards say which of those is true instead of pretending nothing is playing.
 */
final class MediaAccess {
  private MediaAccess(){}

  static final String RESTRICTED="Try Turn on first. If the switch is greyed out, Android is protecting an app installed from a file: open App info, tap ⋮ › Allow restricted settings, then turn it on.";

  /** Card headline for a state with nothing to show. */
  static String headline(int state){return state==LiveHub.LIVE?"Nothing playing":state==LiveHub.CONNECTING?"Connecting…":"Now Playing is off";}
  /** Card second line: what is true and what to do. */
  static String detail(int state){
    switch(state){
      case LiveHub.LIVE:return "Play resumes your last player";
      case LiveHub.CONNECTING:return "Android is starting Now Playing";
      case LiveHub.RESTRICTED_LIKELY:return "Turn on to see what's playing";
      default:return "Turn on to see what's playing";
    }
  }
  static boolean off(int state){return state==LiveHub.OFF||state==LiveHub.RESTRICTED_LIKELY;}

  static Intent accessIntent(Context c){
    return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,new ComponentName(c,AssistantNotifications.class).flattenToString());
  }
  static Intent appInfoIntent(Context c){return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+c.getPackageName()));}

  /** The listener's own switch; the list of listeners on builds without the detail page. */
  static void openAccess(Context c){
    try{c.startActivity(accessIntent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
    catch(RuntimeException noDetail){try{c.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(RuntimeException none){Toast.makeText(c,"This device has no notification access settings",Toast.LENGTH_LONG).show();}}
  }
  static void openAppInfo(Context c){
    try{c.startActivity(appInfoIntent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(RuntimeException e){openAccess(c);}
  }

  /** Turn on: straight to the switch, or, when Android will grey it out, the restricted-settings step first. */
  static void guide(android.app.Activity a){
    boolean restricted=LiveHub.access(a)==LiveHub.RESTRICTED_LIKELY;
    if(a instanceof HomeActivity){
      HomeActivity h=(HomeActivity)a;
      if(!restricted){h.openNotificationAccess();return;}
      Overlay.Sheet s=new Overlay.Sheet(h,"Turn on Now Playing");
      TextView t=Glint.text(h,RESTRICTED,15,430,Glint.INK2);t.setLineSpacing(0,1.15f);s.content.addView(t);
      LinearLayout r=s.row();r.setPadding(0,Glint.dp(h,16),0,0);
      r.addView(Today.primary(h,"Turn on",true,()->{s.close();h.openNotificationAccess();}));
      r.addView(new android.view.View(h),new LinearLayout.LayoutParams(Glint.dp(h,8),1));
      r.addView(Today.pill(h,"App info",null,()->{s.close();h.start(appInfoIntent(h),null);}));
      s.content.addView(r);h.show(s);return;
    }
    if(!restricted){openAccess(a);return;}
    new AlertDialog.Builder(a,R.style.StudioDialog).setTitle("Turn on Now Playing").setMessage(RESTRICTED)
      .setPositiveButton("Turn on",(d,w)->openAccess(a)).setNeutralButton("App info",(d,w)->openAppInfo(a)).setNegativeButton("Not now",null).show();
  }

  /** A quiet stand-in for album art when nothing is playing: a music note on smoked glass (not a second Play button). */
  static Bitmap placeholder(Context c,int px,int ink){
    Bitmap b=Bitmap.createBitmap(Math.max(1,px),Math.max(1,px),Bitmap.Config.ARGB_8888);Canvas k=new Canvas(b);
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0x26FFFFFF);k.drawRect(0,0,px,px,p);   // the art view's own outline rounds it
    p.setColor(ink);float u=px/100f;
    k.drawOval(32*u,58*u,52*u,74*u,p);                                   // the note's head
    k.drawRect(48*u,26*u,53*u,66*u,p);                                    // its stem
    android.graphics.Path flag=new android.graphics.Path();flag.moveTo(48*u,26*u);flag.cubicTo(60*u,30*u,68*u,36*u,66*u,48*u);flag.cubicTo(62*u,40*u,56*u,38*u,53*u,38*u);flag.close();k.drawPath(flag,p);
    return b;
  }
}
