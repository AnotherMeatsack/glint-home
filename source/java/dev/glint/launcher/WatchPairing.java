package dev.glint.launcher;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * The Apple Watch sheet: turn GlintLink on or off, pair by comparing a 6-digit code, see the live link, forget the watch.
 * While this sheet is open (and only then) WatchLink accepts a new pairing, so a stranger nearby can't pair.
 * It updates live from WatchLink's listeners.
 */
final class WatchPairing {
  private WatchPairing(){}
  static final int REQUEST=31;
  private static WeakReference<Runnable> permissionCheck=new WeakReference<>(null);

  static void open(HomeActivity h){
    Overlay.Sheet s=new Overlay.Sheet(h,"Apple Watch");
    TextView a=Glint.text(h,"Glint for Apple Watch talks to this phone directly over Bluetooth.",15,430,Glint.INK);a.setLineSpacing(0,1.12f);s.content.addView(a);
    TextView b=Glint.text(h,"Notifications, what's playing and your next event reach your wrist end-to-end encrypted, never through the internet.",13.5f,430,Glint.INK2);
    b.setLineSpacing(0,1.12f);b.setPadding(0,Glint.dp(h,6),0,Glint.dp(h,14));s.content.addView(b);
    LinearLayout body=new LinearLayout(h);body.setOrientation(LinearLayout.VERTICAL);s.content.addView(body);

    UI ui=new UI(h,s,body);
    WatchLink.Listener listener=st->ui.render();
    Runnable tick=new Runnable(){public void run(){if(WatchLink.state()==WatchLink.State.PAIRED)ui.render();body.postDelayed(this,30_000);}};
    ViewTreeObserver.OnWindowFocusChangeListener focus=has->{if(has)ui.checkPermissions();};
    s.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
      @Override public void onViewAttachedToWindow(View v){
        WatchLink.addListener(listener);WatchLink.pairingOpen(true);
        v.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
        permissionCheck=new WeakReference<>(ui::checkPermissions);
        body.postDelayed(tick,30_000);ui.render();
      }
      @Override public void onViewDetachedFromWindow(View v){
        WatchLink.removeListener(listener);WatchLink.pairingOpen(false);
        v.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
        body.removeCallbacks(tick);
        if(WatchLink.code()!=null)WatchLink.cancelPairing();
      }
    });
    ui.render();
    h.show(s);
  }

  /** Optional: call from HomeActivity.onRequestPermissionsResult when code == REQUEST. The sheet also notices on its own. */
  static void permissionsResult(HomeActivity h,int[] grants){Runnable r=permissionCheck.get();if(r!=null)r.run();}

  static final class UI {
    final HomeActivity h;final Overlay.Sheet s;final LinearLayout body;
    boolean asked,denied,forgetArmed;WatchLink.State shown;

    UI(HomeActivity h,Overlay.Sheet s,LinearLayout body){this.h=h;this.s=s;this.body=body;}

    void checkPermissions(){
      if(!asked)return;
      asked=false;
      if(WatchLink.permitted(h)){denied=false;WatchLink.start(h);}else denied=true;
      render();
    }

    void turnOn(){
      ArrayList<String> missing=new ArrayList<>();
      for(String p:WatchLink.permissions())if(h.checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)missing.add(p);
      boolean bluetooth=WatchLink.permitted(h);
      if(bluetooth){WatchLink.start(h);}
      else WatchLink.prefs(h).edit().putBoolean("on",true).apply();
      if(!missing.isEmpty()){asked=true;h.requestPermissions(missing.toArray(new String[0]),REQUEST);}
      render();
    }

    void render(){
      body.removeAllViews();
      WatchLink.State st=WatchLink.state();
      boolean on=WatchLink.enabled(h),paired=WatchLink.paired(h),permitted=WatchLink.permitted(h);
      if(st==WatchLink.State.PAIRING&&shown!=WatchLink.State.PAIRING)Haptics.arrive(body);
      shown=st;

      if(on&&!permitted){
        badge("Needs Nearby devices permission",Glint.UNAVAILABLE);
        note("Glint uses Bluetooth (Android calls it Nearby devices) only to reach your watch. Without it, the watch can't connect.",13.5f,Glint.INK2);
        LinearLayout r=buttons();
        boolean again=!denied||h.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)||h.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_ADVERTISE);
        if(again)add(r,Today.primary(h,"Allow",false,this::turnOn));
        else add(r,Today.primary(h,"Open settings",true,()->{try{h.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",h.getPackageName(),null)));}catch(Exception ignored){}}));
        add(r,Today.pill(h,"Turn off",null,()->{WatchLink.stop(h);render();}));
        return;
      }

      switch(st){
        case PAIRING:{
          String c=WatchLink.code();if(c==null)c="";
          badge("Pairing",Glint.SYNCED);
          TextView code=Glint.numerals(Glint.text(h,c.length()==6?c.substring(0,3)+" "+c.substring(3):c,44,300,Glint.INK));
          code.setPadding(0,Glint.dp(h,10),0,Glint.dp(h,4));code.setContentDescription("Code "+c.replace(""," ").trim());body.addView(code);
          if(WatchLink.confirmed())note("Confirmed. Now confirm on your watch…",13.5f,Glint.INK2);
          else note("Check that your watch shows the same code, then confirm on both.",13.5f,Glint.INK2);
          LinearLayout r=buttons();
          if(!WatchLink.confirmed())add(r,Today.primary(h,"Confirm",false,()->{Haptics.confirm(body);WatchLink.confirm();}));
          add(r,Today.pill(h,"Cancel",null,()->{WatchLink.cancelPairing();render();}));
          note("If the codes differ, cancel: something else is trying to connect.",12.5f,Glint.INK3);
          return;
        }
        case PAIRED:{
          long last=WatchLink.lastSync(h);
          badge(last>0?"Connected · synced "+ago(last):"Connected",Glint.LIVE);
          break;
        }
        case CONNECTED:badge("Watch nearby · connecting…",Glint.SYNCED);break;
        case ADVERTISING:
          badge("Waiting for your watch",Glint.SYNCED);
          note(paired?"Open Glint on your Apple Watch. It reconnects on its own when it's nearby.":"Open Glint on your Apple Watch and tap Pair. Keep this sheet open while you pair.",13.5f,Glint.INK2);
          break;
        case NO_BLUETOOTH:badge("Bluetooth is off",Glint.UNAVAILABLE);break;
        case NO_PERMISSION:badge("Needs Nearby devices permission",Glint.UNAVAILABLE);break;
        default:
          badge(on?"Starting…":"Off",on?Glint.SYNCED:Glint.SAVED);
          if(!on)note(paired?"Your watch stays paired. Turn on to reconnect.":"Turn on, then open Glint on your Apple Watch to pair.",13.5f,Glint.INK2);
          break;
      }

      LinearLayout r=buttons();
      if(st==WatchLink.State.NO_BLUETOOTH)add(r,Today.primary(h,"Turn on Bluetooth",false,()->{try{h.startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));}catch(Exception e){try{h.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));}catch(Exception ignored){}}}));
      if(!on||!WatchLink.running())add(r,Today.primary(h,"Turn on",false,()->{Haptics.confirm(body);turnOn();}));
      else add(r,Today.pill(h,"Turn off",null,()->{Haptics.confirm(body);WatchLink.stop(h);body.postDelayed(this::render,150);}));
      if(paired){
        r=buttons();r.setPadding(0,Glint.dp(h,10),0,0);
        TextView[] f=new TextView[1];
        f[0]=Today.pill(h,forgetArmed?"Tap again to forget":"Forget watch",null,()->{
          if(!forgetArmed){forgetArmed=true;render();body.postDelayed(()->{if(forgetArmed){forgetArmed=false;render();}},3500);return;}
          forgetArmed=false;Haptics.confirm(body);WatchLink.forget(h);render();
        });
        f[0].setTextColor(Glint.ALERT);add(r,f[0]);
      }
      if(paired&&st!=WatchLink.State.PAIRED&&on)note("To pair a different watch, open Glint on it and tap Pair while this sheet is open. It replaces this one.",12.5f,Glint.INK3);
    }

    void badge(String words,int dot){TextView t=Glint.badge(h,words,dot);t.setTextSize(13.5f);body.addView(t);}
    void note(String words,float sp,int color){TextView t=Glint.text(h,words,sp,430,color);t.setLineSpacing(0,1.12f);t.setPadding(0,Glint.dp(h,8),0,0);body.addView(t);}
    LinearLayout buttons(){LinearLayout r=s.row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,Glint.dp(h,16),0,0);body.addView(r);return r;}
    void add(LinearLayout r,View v){if(r.getChildCount()>0)r.addView(new View(h),new LinearLayout.LayoutParams(Glint.dp(h,8),1));r.addView(v);}
  }

  static String ago(long t){
    long m=Math.max(0,(System.currentTimeMillis()-t)/60000);
    if(m<1)return "just now";if(m<60)return m+" min ago";
    long hh=m/60;if(hh<24)return hh+" h ago";
    long d=hh/24;return d+(d==1?" day ago":" days ago");
  }
}
