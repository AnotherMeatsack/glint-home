package dev.glint.launcher;

import android.database.Cursor;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.view.Gravity;
import android.widget.*;
import java.util.ArrayList;

/** Sound picker page: the phone's alarm sounds (and None); tapping one previews it on the alarm stream and ticks it. */
final class ClockSounds extends ClockNav.Page {
  interface Pick{void picked(String sound,String name);}
  final ClockActivity a;String selected;final Pick pick;Ringtone preview;final ArrayList<ImageView> checks=new ArrayList<>();final ArrayList<String> values=new ArrayList<>();

  ClockSounds(ClockActivity a,int bg,String current,Pick pick){
    super(a,a.p,"Sound",false,bg);this.a=a;this.selected=current==null?"":current;this.pick=pick;
    body.addView(ClockUi.header(a,p,"ALARM SOUNDS"));
    LinearLayout g=ClockUi.group(a,p);body.addView(g);
    add(g,"","Default ("+defaultName(a)+")");
    try{
      RingtoneManager rm=new RingtoneManager(a);rm.setType(RingtoneManager.TYPE_ALARM);Cursor c=rm.getCursor();
      int n=0;while(c!=null&&c.moveToNext()&&n<80){Uri u=rm.getRingtoneUri(c.getPosition());String title=c.getString(RingtoneManager.TITLE_COLUMN_INDEX);if(u!=null)add(g,u.toString(),title);n++;}
    }catch(Throwable ignored){}
    body.addView(ClockUi.header(a,p,""));
    LinearLayout g2=ClockUi.group(a,p);body.addView(g2);add(g2,"silent","None");
    TextView note=ClockUi.text(a,"With None, the alarm only vibrates.",13,430,p.label2);note.setPadding(Math.round(32*d),Math.round(8*d),Math.round(32*d),0);body.addView(note);
  }
  static String defaultName(android.content.Context c){
    try{Ringtone r=RingtoneManager.getRingtone(c,ClockRing.defaultAlarm(c));String t=r==null?null:r.getTitle(c);if(t!=null&&!t.isEmpty())return t;}catch(Throwable ignored){}
    return "Alarm";
  }
  static String name(android.content.Context c,String sound){
    if(sound==null||sound.isEmpty())return defaultName(c);if("silent".equals(sound))return "None";
    try{Ringtone r=RingtoneManager.getRingtone(c,Uri.parse(sound));String t=r==null?null:r.getTitle(c);if(t!=null)return t;}catch(Throwable ignored){}
    return "Custom";
  }
  void add(LinearLayout g,String value,String title){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(Math.round(16*d),0,Math.round(16*d),0);r.setMinimumHeight(Math.round(46*d));
    ImageView ck=new ImageView(a);ClockUi.Glyph gl=new ClockUi.Glyph("check",p.orange);gl.weight=2.4f;ck.setImageDrawable(gl);
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(Math.round(18*d),Math.round(18*d));cl.rightMargin=Math.round(12*d);r.addView(ck,cl);
    TextView t=ClockUi.text(a,title,17,430,p.label);t.setSingleLine();r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
    ck.setVisibility(value.equals(selected)?ImageView.VISIBLE:ImageView.INVISIBLE);checks.add(ck);values.add(value);
    r.setBackground(ClockUi.pressable(p));r.setContentDescription(title);
    r.setOnClickListener(v->{selected=value;for(int i=0;i<checks.size();i++)checks.get(i).setVisibility(values.get(i).equals(value)?ImageView.VISIBLE:ImageView.INVISIBLE);Haptics.tick(v);play(value);if(pick!=null)pick.picked(value,title);});
    ClockUi.addRow(a,p,g,r);
  }
  void play(String value){
    stop();Uri u=ClockRing.soundUri(a,value);if(u==null)return;
    try{preview=RingtoneManager.getRingtone(a,u);if(preview!=null){preview.setAudioAttributes(ClockRing.alarmAttrs());preview.play();}}catch(Throwable ignored){}
  }
  void stop(){if(preview!=null){try{preview.stop();}catch(Throwable ignored){}preview=null;}}
  @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
}
