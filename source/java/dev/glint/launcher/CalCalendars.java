package dev.glint.launcher;

import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The Calendars sheet: every calendar on the phone grouped by account, each shown or hidden in this app with a tap. */
final class CalCalendars extends CalPage.Sheet {
  CalCalendars(CalAppActivity a){
    super(a,"Calendars");left.setVisibility(INVISIBLE);action("Done",this::close);rebuild();
  }
  List<CalStore.Cal> built;
  void maybeRebuild(){if(a.store.calendars!=built)rebuild();}
  void rebuild(){
    body.removeAllViews();CalStore st=a.store;List<CalStore.Cal> cals=st.calendars;built=cals;
    if(cals.isEmpty()){TextView t=CalUi.text(a,st.canRead()?"There are no calendars on this phone yet.":"Calendar access is off.",15,430,CalUi.LABEL2);t.setGravity(Gravity.CENTER);t.setPadding(a.dp(30),a.dp(40),a.dp(30),a.dp(40));body.addView(t);return;}
    LinkedHashMap<String,ArrayList<CalStore.Cal>> groups=new LinkedHashMap<>();
    ArrayList<CalStore.Cal> sorted=new ArrayList<>(cals);sorted.sort((x,y)->{int k=Integer.compare(rank(x),rank(y));if(k!=0)return k;k=x.account.compareToIgnoreCase(y.account);return k!=0?k:x.name.compareToIgnoreCase(y.name);});
    for(CalStore.Cal c:sorted){String key=c.source()+(c.source().equals("Google")||c.source().equals("CalDAV")||c.source().equals("Exchange")?" · "+c.account:"");groups.computeIfAbsent(key,k->new ArrayList<>()).add(c);}
    for(Map.Entry<String,ArrayList<CalStore.Cal>> e:groups.entrySet()){
      TextView head=CalUi.text(a,e.getKey().toUpperCase(Locale.getDefault()),13,500,CalUi.LABEL2);head.setPadding(a.dp(32),a.dp(4),a.dp(32),a.dp(7));head.setSingleLine();head.setEllipsize(TextUtils.TruncateAt.END);body.addView(head);
      LinearLayout g=CalUi.group(a,CalUi.SHEET_CELL);body.addView(g);
      for(CalStore.Cal c:e.getValue())CalUi.addRow(g,row(c),54);
      CalStore.Cal first=e.getValue().get(0);
      String foot=null;
      if(first.mirror()){
        long last=ICloudSync.lastSync(a);String err=ICloudSync.lastError(a);
        foot="Copied from iCloud by Glint. Read-only on this phone."+(last>0?" Updated "+(CalStore.dayOf(last)==CalStore.today()?CalText.time(a,last):CalText.fmt("MMMd",last)+", "+CalText.time(a,last))+".":"")+(err.isEmpty()?"":" "+err);
      }else if(!first.writable())foot="Read-only.";
      if(foot!=null){TextView f=CalUi.text(a,foot,13,430,CalUi.LABEL2);f.setPadding(a.dp(32),0,a.dp(32),a.dp(20));LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)g.getLayoutParams();lp.bottomMargin=a.dp(8);body.addView(f);}
    }
    boolean anyShown=false;for(CalStore.Cal c:cals)if(st.shown(c.id)){anyShown=true;break;}
    boolean hide=anyShown;
    TextView all=CalUi.text(a,hide?"Hide All":"Show All",17,450,CalUi.RED);all.setGravity(Gravity.CENTER);all.setMinHeight(a.dp(48));
    LinearLayout g=CalUi.group(a,CalUi.SHEET_CELL);all.setBackground(CalUi.cellBg(CalUi.SHEET_CELL));CalUi.addRow(g,all,0);body.addView(g);
    all.setOnClickListener(v->{Haptics.tick(v);for(CalStore.Cal c:a.store.calendars)a.store.prefs.edit().putBoolean("v_"+c.id,!hide).apply();a.store.notifyChanged();rebuild();});
  }
  static int rank(CalStore.Cal c){switch(c.source()){case "iCloud":return 0;case "iCloud (DAVx5)":return 1;case "Google":return 2;case "On My Phone":return 3;default:return 4;}}
  View row(CalStore.Cal c){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(a.dp(16),0,a.dp(16),0);r.setMinimumHeight(a.dp(50));
    boolean on=a.store.shown(c.id);View dot=new View(a);CalUi.Dot dd=new CalUi.Dot(c.color).checked(on);dot.setBackground(dd);r.addView(dot,new LinearLayout.LayoutParams(a.dp(24),a.dp(24)));
    LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(a.dp(14),a.dp(8),0,a.dp(8));
    TextView n=CalUi.text(a,c.name,17,430,CalUi.LABEL);n.setSingleLine();n.setEllipsize(TextUtils.TruncateAt.END);words.addView(n);
    if(!c.writable()&&!c.mirror()){TextView s=CalUi.text(a,"Read-only",13,430,CalUi.LABEL2);words.addView(s);}
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setBackground(CalUi.cellBg(CalUi.SHEET_CELL));
    r.setContentDescription(c.name+(on?", shown":", hidden"));
    r.setOnClickListener(v->{boolean now=!a.store.shown(c.id);Haptics.tick(v);a.store.setShown(c.id,now);dd.checked(now);r.setContentDescription(c.name+(now?", shown":", hidden"));});
    return r;
  }
}
