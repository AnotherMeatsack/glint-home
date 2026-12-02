package dev.glint.launcher;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Alarms tab: big times with a label and a switch; tap to edit, swipe or Edit to delete, + to add. Above the list,
 * plain warnings for anything that would stop an alarm being seen or heard, each with a button to fix it.
 */
final class ClockAlarms extends ClockNav.Page implements ClockActivity.Tab {
  final ClockActivity a;boolean editing;final TextView editBtn;final LinearLayout warnings,list;ArrayList<ClockStore.Alarm> alarms=new ArrayList<>();
  final ArrayList<Row> rows=new ArrayList<>();

  ClockAlarms(ClockActivity a){
    super(a,a.p,"Alarms",true,a.p.bg);this.a=a;
    editBtn=ClockUi.barChip(a,p,"Edit",this::toggleEdit);left.addView(editBtn,new LinearLayout.LayoutParams(-2,Math.round(40*d)));
    right.addView(ClockUi.barGlyph(a,p,"plus","Add alarm",()->edit(null)),new LinearLayout.LayoutParams(Math.round(40*d),Math.round(40*d)));
    warnings=new LinearLayout(a);warnings.setOrientation(LinearLayout.VERTICAL);body.addView(warnings,new LinearLayout.LayoutParams(-1,-2));
    list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);body.addView(list,new LinearLayout.LayoutParams(-1,-2));
    refresh();
  }
  @Override public View view(){return this;}
  @Override public void visible(boolean on){if(on)refresh();else if(editing)toggleEdit();}

  void refresh(){alarms=ClockStore.alarms(a);rebuild();checks();}

  void rebuild(){
    list.removeAllViews();rows.clear();
    if(alarms.isEmpty()){TextView e=ClockUi.text(a,"No Alarms",24,600,p.label3);e.setGravity(Gravity.CENTER);e.setPadding(0,Math.round(170*d),0,0);list.addView(e,new LinearLayout.LayoutParams(-1,-2));return;}
    list.addView(ClockUi.hairline(a,p,16));
    for(ClockStore.Alarm al:alarms){
      Row r=new Row(a,al);rows.add(r);
      ClockUi.SwipeRow sw=new ClockUi.SwipeRow(a,p,r,()->delete(al.id));r.swipe=sw;
      LinearLayout wrap=new LinearLayout(a);wrap.setOrientation(LinearLayout.VERTICAL);wrap.addView(sw,new LinearLayout.LayoutParams(-1,-2));wrap.addView(ClockUi.hairline(a,p,16));
      list.addView(wrap,new LinearLayout.LayoutParams(-1,-2));r.edit(editing,false);
    }
  }
  void delete(int id){ClockStore.remove(a,id);a.getSystemService(android.app.AlarmManager.class).cancel(ClockSchedule.firePI(a,id));ClockSchedule.scheduleAll(a,ClockSchedule.MODE_NORMAL);a.getSystemService(android.app.NotificationManager.class).cancel(ClockRing.NOTIF_SNOOZED+id);alarms=ClockStore.alarms(a);rebuild();if(alarms.isEmpty()&&editing)toggleEdit();}
  void toggleEdit(){editing=!editing;editBtn.setText(editing?"Done":"Edit");editBtn.setTextColor(editing?p.orange:p.label);for(Row r:rows)r.edit(editing,true);if(ClockUi.SwipeRow.open!=null)ClockUi.SwipeRow.open.close();}

  /** Problems that would make an alarm silent or invisible, shown as cards with a fix button. */
  void checks(){
    warnings.removeAllViews();
    boolean any=false;for(ClockStore.Alarm al:alarms)if(al.enabled)any=true;
    if(!ClockSchedule.notificationsAllowed(a))warn("Notifications are off for Glint","Alarms can't appear on the lock screen without them.","Turn On",()->{if(a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED&&!a.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)&&!ClockStore.prefs(a).getBoolean("asked_notify",false)){ClockStore.prefs(a).edit().putBoolean("asked_notify",true).apply();a.askNotifications();}else open(ClockSchedule.notificationSettings(a));});
    else if(!ClockSchedule.alarmChannelOk(a))warn("Alarm notifications are muted","Set “Alarms and timers” back to alert so alarms can take over the screen.","Open Settings",()->open(ClockSchedule.channelSettings(a)));
    if(!ClockSchedule.fullScreenAllowed(a))warn("Alarms can't take over the screen","Allow full-screen notifications so a ringing alarm fills the lock screen. Without it you only get a banner.","Allow",()->open(ClockSchedule.fullScreenSettings(a)));
    if(!ClockSchedule.canExact(a))warn("Alarms may ring late","Allow Alarms & reminders so alarms ring exactly on time.","Allow",()->open(ClockSchedule.exactSettings(a)));
    if(any&&ClockSchedule.alarmVolumeOff(a))warn("Alarm volume is off","Alarms will only vibrate. Turn up the alarm volume in Sounds.","Sound Settings",()->open(new Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)));
  }
  void open(Intent i){try{a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){try{a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+a.getPackageName())));}catch(Exception ignored){}}}
  void warn(String title,String text,String button,Runnable fix){
    LinearLayout card=new LinearLayout(a);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(ClockUi.round(p.dark?0xFF2A1F0D:0xFFFFF4E0,14*d));card.setPadding(Math.round(16*d),Math.round(14*d),Math.round(16*d),Math.round(12*d));
    TextView t=ClockUi.text(a,title,16,650,p.label);card.addView(t);
    TextView s=ClockUi.text(a,text,14,430,p.label2);s.setPadding(0,Math.round(4*d),0,Math.round(8*d));card.addView(s);
    TextView b=ClockUi.text(a,button,16,620,p.orange);b.setPadding(0,Math.round(4*d),0,Math.round(4*d));b.setOnClickListener(v->fix.run());ClockUi.pressFade(b);card.addView(b);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=Math.round(16*d);lp.bottomMargin=Math.round(10*d);warnings.addView(card,lp);
  }

  static String[] hm(Context c,int hour,int minute){
    if(DateFormat.is24HourFormat(c))return new String[]{String.format(Locale.getDefault(),"%02d:%02d",hour,minute),""};
    int h=hour%12;if(h==0)h=12;return new String[]{String.format(Locale.getDefault(),"%d:%02d",h,minute),hour<12?"AM":"PM"};
  }

  final class Row extends LinearLayout {
    final ClockStore.Alarm al;final TextView time,ampm,sub;final ClockUi.Switch sw;final ImageView minus;final LinearLayout inner;ClockUi.SwipeRow swipe;
    Row(Context c,ClockStore.Alarm al){
      super(c);this.al=al;
      inner=new LinearLayout(c);inner.setGravity(Gravity.CENTER_VERTICAL);inner.setPadding(Math.round(16*d),Math.round(8*d),Math.round(16*d),Math.round(12*d));inner.setMinimumHeight(Math.round(100*d));
      minus=new ImageView(c);ClockUi.Glyph mg=new ClockUi.Glyph("minus.circle",p.red);mg.knock=0xFFFFFFFF;minus.setImageDrawable(mg);minus.setContentDescription("Delete alarm");minus.setOnClickListener(v->{if(swipe!=null)swipe.reveal();});
      LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(Math.round(24*d),Math.round(24*d));ml.rightMargin=Math.round(14*d);inner.addView(minus,ml);minus.setVisibility(GONE);
      LinearLayout words=new LinearLayout(c);words.setOrientation(VERTICAL);
      String[] s=hm(c,al.hour,al.minute);
      time=Glint.numerals(ClockUi.text(c,s[0],58,220,p.label));time.setSingleLine();
      ampm=ClockUi.text(c,s[1],30,300,p.label);ampm.setPadding(Math.round(4*d),0,0,Math.round(7*d));if(s[1].isEmpty())ampm.setVisibility(GONE);
      LinearLayout clock=new LinearLayout(c);clock.setGravity(Gravity.BOTTOM);clock.addView(time);clock.addView(ampm);words.addView(clock);
      String detail=al.title()+(al.days==0?"":", "+ClockStore.repeatText(al.days).toLowerCase(Locale.ROOT));
      if(al.enabled&&al.snoozeUntil>System.currentTimeMillis())detail="Snoozed until "+ClockRing.time(c,al.snoozeUntil);
      sub=ClockUi.text(c,detail,15,430,p.label);sub.setSingleLine();sub.setEllipsize(TextUtils.TruncateAt.END);words.addView(sub);
      inner.addView(words,new LayoutParams(0,-2,1));
      sw=new ClockUi.Switch(c,p,al.enabled);sw.setContentDescription(al.title()+" "+s[0]+" "+s[1]);
      sw.listener=on->toggle(on);inner.addView(sw);
      addView(inner,new LayoutParams(-1,-2));
      inner.setBackground(ClockUi.pressable(p));inner.setOnClickListener(v->ClockAlarms.this.edit(al));
      dim(!al.enabled);
    }
    void dim(boolean off){int col=off?p.label2:p.label;time.setTextColor(col);ampm.setTextColor(col);sub.setTextColor(col);}
    void toggle(boolean on){
      ClockStore.Alarm x=ClockStore.alarm(a,al.id);if(x==null)return;x.enabled=on;x.snoozeUntil=0;x.nextAt=0;ClockStore.put(a,x);ClockSchedule.scheduleAll(a,ClockSchedule.MODE_NORMAL);
      al.enabled=on;dim(!on);if(on){a.askNotifications();toastNext(x.id);}checks();
    }
    void edit(boolean on,boolean animate){
      minus.setVisibility(on?VISIBLE:GONE);sw.setVisibility(on?GONE:VISIBLE);
      if(animate&&StudioMotion.enabled(getContext())){inner.setTranslationX(on?-38*d:38*d);Spring.to(inner,Spring.X,0,Spring.STANDARD);}
    }
  }

  /** "Alarm in 7 hours and 12 minutes", like Android users expect after setting one. */
  void toastNext(int id){
    ClockStore.Alarm x=ClockStore.alarm(a,id);if(x==null||!x.enabled||x.nextAt<=0)return;
    long ms=x.nextAt-System.currentTimeMillis();long mins=Math.max(1,(ms+59_999)/60_000);long days=mins/1440,hours=(mins%1440)/60,m=mins%60;
    StringBuilder b=new StringBuilder("Alarm in ");
    if(days>0)b.append(days).append(days==1?" day":" days");
    if(hours>0){if(days>0)b.append(m>0?", ":" and ");b.append(hours).append(hours==1?" hour":" hours");}
    if(m>0&&days==0){if(hours>0)b.append(" and ");b.append(m).append(m==1?" minute":" minutes");}
    Toast.makeText(a,b.toString(),Toast.LENGTH_SHORT).show();
  }

  // ---------------- editor ----------------
  void edit(ClockStore.Alarm existing){
    if(editing&&existing==null)toggleEdit();
    final ClockStore.Alarm al=existing==null?new ClockStore.Alarm():existing.copy();
    if(existing==null){java.util.Calendar now=java.util.Calendar.getInstance();al.hour=now.get(java.util.Calendar.HOUR_OF_DAY);al.minute=now.get(java.util.Calendar.MINUTE);}
    ClockNav.Sheet s=new ClockNav.Sheet(a,p,a);int bg=s.sheetBg(p);
    ClockNav.Page page=new ClockNav.Page(a,p,existing==null?"Add Alarm":"Edit Alarm",false,bg);
    page.left.addView(ClockUi.barText(a,"Cancel",p.orange,false,s::close));
    final Runnable[] readWheels=new Runnable[1];
    page.right.addView(ClockUi.barText(a,"Save",p.orange,true,()->{if(readWheels[0]!=null)readWheels[0].run();save(al,existing==null);s.close();}));

    // Time wheels
    boolean h24=DateFormat.is24HourFormat(a);ClockWheel.Group wheels=new ClockWheel.Group(a,p);
    final ClockWheel hw,mw;final ClockWheel[] ap=new ClockWheel[1];
    if(h24){
      hw=new ClockWheel(a,p,24,true,i->String.format(Locale.getDefault(),"%02d",i));hw.name="Hour";hw.align(Gravity.END);
      mw=new ClockWheel(a,p,60,true,i->String.format(Locale.getDefault(),"%02d",i));mw.name="Minute";
      hw.set(al.hour,false);mw.set(al.minute,false);
      wheels.addView(hw,new LinearLayout.LayoutParams(Math.round(84*d),-1));wheels.addView(mw,new LinearLayout.LayoutParams(Math.round(84*d),-1));
    }else{
      hw=new ClockWheel(a,p,12,true,i->String.valueOf(i==0?12:i));hw.name="Hour";
      mw=new ClockWheel(a,p,60,true,i->String.format(Locale.getDefault(),"%02d",i));mw.name="Minute";
      ap[0]=new ClockWheel(a,p,2,false,i->i==0?"AM":"PM");ap[0].name="";
      hw.set(al.hour%12,false);mw.set(al.minute,false);ap[0].set(al.hour<12?0:1,false);
      wheels.addView(hw,new LinearLayout.LayoutParams(Math.round(74*d),-1));wheels.addView(mw,new LinearLayout.LayoutParams(Math.round(74*d),-1));wheels.addView(ap[0],new LinearLayout.LayoutParams(Math.round(74*d),-1));
    }
    ClockWheel.Listener l=(w,i)->{
      if(h24){al.hour=hw.index();}else{al.hour=hw.index()+(ap[0].index()==1?12:0);}
      al.minute=mw.index();
    };
    hw.listener=l;mw.listener=l;if(ap[0]!=null)ap[0].listener=l;readWheels[0]=()->l.selected(hw,0);
    LinearLayout.LayoutParams wl=new LinearLayout.LayoutParams(-1,Math.round(216*d));wl.topMargin=Math.round(4*d);wl.bottomMargin=Math.round(18*d);page.body.addView(wheels,wl);

    LinearLayout g=ClockUi.group(a,p);g.setBackground(ClockUi.round(p.dark?0xFF2C2C2E:0xFFFFFFFF,12*d));page.body.addView(g);
    LinearLayout repeat=ClockUi.row(a,p,"Repeat",ClockStore.repeatText(al.days),true,null);
    repeat.setOnClickListener(v->s.stack.push(repeatPage(s,al,repeat,bg)));repeat.setBackground(ClockUi.pressable(p));ClockUi.addRow(a,p,g,repeat);
    LinearLayout labelRow=new LinearLayout(a);labelRow.setGravity(Gravity.CENTER_VERTICAL);labelRow.setPadding(Math.round(16*d),0,Math.round(16*d),0);labelRow.setMinimumHeight(Math.round(48*d));
    labelRow.addView(ClockUi.text(a,"Label",17,430,p.label));
    EditText label=new EditText(a);label.setBackground(null);label.setText(al.label);label.setHint("Alarm");label.setHintTextColor(p.label3);label.setTextColor(p.label2);label.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    label.setSingleLine();label.setImeOptions(EditorInfo.IME_ACTION_DONE);label.setTypeface(Glint.inter(a));label.setTextSize(17);label.setPadding(Math.round(12*d),0,0,0);
    label.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence x,int y,int z,int w){}public void onTextChanged(CharSequence x,int y,int z,int w){}public void afterTextChanged(android.text.Editable e){al.label=e.toString().trim();}});
    label.setOnEditorActionListener((v,id,ev)->{v.clearFocus();a.getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(),0);return true;});
    labelRow.addView(label,new LinearLayout.LayoutParams(0,Math.round(46*d),1));ClockUi.addRow(a,p,g,labelRow);
    LinearLayout sound=ClockUi.row(a,p,"Sound",ClockSounds.name(a,al.sound),true,null);
    sound.setOnClickListener(v->{ClockSounds sp=new ClockSounds(a,bg,al.sound,(val,name)->{al.sound=val;ClockUi.rowValue(sound).setText(name);});backButton(s,sp);sp.insets(0,a.insetBottom);s.stack.push(sp);});
    sound.setBackground(ClockUi.pressable(p));ClockUi.addRow(a,p,g,sound);
    LinearLayout snooze=ClockUi.row(a,p,"Snooze","",false,null);ClockUi.Switch ss=new ClockUi.Switch(a,p,al.snooze);ss.setContentDescription("Snooze");ss.listener=on->al.snooze=on;snooze.addView(ss);ClockUi.addRow(a,p,g,snooze);

    if(existing!=null){
      LinearLayout g2=ClockUi.group(a,p);g2.setBackground(ClockUi.round(p.dark?0xFF2C2C2E:0xFFFFFFFF,12*d));LinearLayout.LayoutParams l2=(LinearLayout.LayoutParams)g2.getLayoutParams();l2.topMargin=Math.round(28*d);
      TextView del=ClockUi.text(a,"Delete Alarm",17,430,p.red);del.setGravity(Gravity.CENTER);del.setMinHeight(Math.round(48*d));del.setBackground(ClockUi.pressable(p));
      del.setOnClickListener(v->{s.close();delete(existing.id);});g2.addView(del,new LinearLayout.LayoutParams(-1,-2));page.body.addView(g2,l2);
    }
    page.insets(0,a.insetBottom);
    s.stack.root(page);a.openSheet(s);
  }
  void backButton(ClockNav.Sheet s,ClockNav.Page page){
    LinearLayout b=new LinearLayout(a);b.setGravity(Gravity.CENTER_VERTICAL);b.setMinimumHeight(Math.round(44*d));b.setPadding(0,0,Math.round(8*d),0);
    ImageView ch=new ImageView(a);ClockUi.Glyph g=new ClockUi.Glyph("chevron.left",p.orange);g.weight=2.6f;ch.setImageDrawable(g);b.addView(ch,new LinearLayout.LayoutParams(Math.round(24*d),Math.round(24*d)));
    b.addView(ClockUi.text(a,"Back",17,430,p.orange));b.setContentDescription("Back");b.setOnClickListener(v->s.stack.pop());ClockUi.pressFade(b);
    page.left.addView(b);
  }
  ClockNav.Page repeatPage(ClockNav.Sheet s,ClockStore.Alarm al,LinearLayout repeatRow,int bg){
    ClockNav.Page page=new ClockNav.Page(a,p,"Repeat",false,bg);backButton(s,page);
    LinearLayout g=ClockUi.group(a,p);g.setBackground(ClockUi.round(p.dark?0xFF2C2C2E:0xFFFFFFFF,12*d));LinearLayout.LayoutParams gl=(LinearLayout.LayoutParams)g.getLayoutParams();gl.topMargin=Math.round(12*d);page.body.addView(g,gl);
    String[] names={"Every Sunday","Every Monday","Every Tuesday","Every Wednesday","Every Thursday","Every Friday","Every Saturday"};
    int[] order={0,1,2,3,4,5,6};
    for(int i:order){
      final int bit=1<<i;LinearLayout r=ClockUi.row(a,p,names[i],"",false,null);
      ImageView ck=new ImageView(a);ClockUi.Glyph cg=new ClockUi.Glyph("check",p.orange);cg.weight=2.4f;ck.setImageDrawable(cg);r.addView(ck,new LinearLayout.LayoutParams(Math.round(18*d),Math.round(18*d)));
      ck.setVisibility((al.days&bit)!=0?View.VISIBLE:View.INVISIBLE);
      r.setBackground(ClockUi.pressable(p));
      r.setOnClickListener(v->{al.days^=bit;ck.setVisibility((al.days&bit)!=0?View.VISIBLE:View.INVISIBLE);Haptics.tick(v);ClockUi.rowValue(repeatRow).setText(ClockStore.repeatText(al.days));});
      ClockUi.addRow(a,p,g,r);
    }
    page.insets(0,a.insetBottom);
    return page;
  }
  void save(ClockStore.Alarm al,boolean isNew){
    if(isNew)al.id=ClockStore.newId(a);
    al.enabled=true;al.snoozeUntil=0;al.nextAt=0;
    ClockStore.put(a,al);ClockSchedule.scheduleAll(a,ClockSchedule.MODE_NORMAL);
    a.getSystemService(android.app.NotificationManager.class).cancel(ClockRing.NOTIF_SNOOZED+al.id);
    Haptics.confirm(this);a.askNotifications();
    alarms=ClockStore.alarms(a);rebuild();checks();toastNext(al.id);
  }
}
