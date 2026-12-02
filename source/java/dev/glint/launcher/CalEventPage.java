package dev.glint.launcher;

import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.text.util.Linkify;
import android.view.*;
import android.widget.*;

/** Event details: what, where, when, repeat, calendar, alerts, invitees and notes, with Edit and Delete Event. */
final class CalEventPage extends CalPage {
  CalStore.Ev ev;CalStore.Detail det;final BounceScroll scroll;final LinearLayout col;final TextView edit;

  CalEventPage(CalAppActivity a,CalStore.Ev ev){
    super(a);this.ev=ev;
    scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);scroll.addView(col);
    chrome(scroll,scroll);
    navLeft.addView(CalUi.backButton(a,backLabel(),a::pop));
    edit=CalUi.barButton(a,"Edit",false,this::edit);edit.setVisibility(INVISIBLE);navRight.addView(edit);
    navTitle.setText("Event Details");navTitle.setAlpha(0);nav.material(0);
    scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{nav.material(Math.min(1,y/(float)dp(10)));navTitle.setAlpha(Math.max(0,Math.min(1,(y-dp(40))/(float)dp(20))));});
    build();refresh();
  }
  String backLabel(){
    CalPage below=a.top();
    if(below instanceof CalSearch)return "Search";
    if(below instanceof CalAppActivity.Home){CalAppActivity.Home h=(CalAppActivity.Home)below;
      switch(h.level){case CalAppActivity.DAY:return CalText.day("MMMMd",h.dayV.day());case CalAppActivity.LIST:return "List";case CalAppActivity.MONTH:return CalText.monthName(h.monthV.topMonth());default:return "Calendar";}}
    return "Back";
  }
  @Override boolean allowBackFrom(float x){return true;}   // iOS 26: swipe back from anywhere on the page
  @Override void insets(int top,int bottom){super.insets(top,bottom);col.setPadding(0,top+dp(NAV)+dp(6),0,bottom+dp(40));}
  void refresh(){a.store.detail(ev.id,dd->{if(dd==null){if(a.top()==this)a.pop();return;}det=dd;build();});}

  void build(){
    col.removeAllViews();CalAppActivity c=a;
    CalStore.Cal cal=a.store.cal(det!=null?det.cal:ev.cal);boolean writable=cal!=null&&cal.writable();
    LinearLayout head=new LinearLayout(c);head.setOrientation(LinearLayout.VERTICAL);head.setPadding(dp(20),dp(8),dp(20),dp(22));
    TextView t=CalUi.text(c,det!=null&&!det.title.trim().isEmpty()?det.title:ev.title,24,700,CalUi.LABEL);t.setTextIsSelectable(true);head.addView(t);
    String loc=det!=null?det.location:ev.location;
    if(loc!=null&&!loc.trim().isEmpty()){
      TextView l=CalUi.text(c,loc.trim(),16,430,CalUi.LABEL2);l.setPadding(0,dp(4),0,0);head.addView(l);
      l.setOnClickListener(v->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(loc.trim()))));}catch(Exception e){a.banner("No maps app is available");}});
      l.setContentDescription("Location, "+loc+". Opens in Maps.");
    }
    TextView date=CalUi.text(c,CalText.when(c,ev),16,450,CalUi.LABEL);date.setPadding(0,dp(16),0,0);head.addView(date);
    if(!ev.allDay){TextView hrs=CalUi.text(c,CalText.hours(c,ev),16,450,CalUi.LABEL);hrs.setPadding(0,dp(3),0,0);head.addView(hrs);}
    String rule=det!=null?det.rrule:ev.rrule;String rep=CalText.repeatSentence(rule);
    if(rep!=null){TextView r=CalUi.text(c,rep,15,430,CalUi.LABEL2);r.setPadding(0,dp(3),0,0);head.addView(r);}
    if(ev.invited){TextView inv=CalUi.text(c,"Invitation — not answered yet",15,520,CalUi.RED);inv.setPadding(0,dp(8),0,0);head.addView(inv);}
    col.addView(head);

    LinearLayout g1=CalUi.group(c,CalUi.PAGE_CELL);col.addView(g1);
    LinearLayout calRow=plain("Calendar",cal==null?"":cal.name);
    if(cal!=null){TextView v=calRow.findViewWithTag("value");CalUi.Dot dot=new CalUi.Dot(cal.color);int s=dp(11);dot.setBounds(0,0,s,s);v.setCompoundDrawables(dot,null,null,null);v.setCompoundDrawablePadding(dp(7));}
    CalUi.addRow(g1,calRow,16);
    if(det!=null){
      LinearLayout g2=CalUi.group(c,CalUi.PAGE_CELL);col.addView(g2);
      CalUi.addRow(g2,plain("Alert",det.alarms.isEmpty()?"None":CalText.alertLabel(det.alarms.get(0),det.allDay)),16);
      if(det.alarms.size()>1)CalUi.addRow(g2,plain("Second Alert",CalText.alertLabel(det.alarms.get(1),det.allDay)),16);
      if(!det.attendees.isEmpty()||!det.organizer.isEmpty()&&!det.attendees.isEmpty()){
        LinearLayout g3=CalUi.group(c,CalUi.PAGE_CELL);col.addView(g3);
        if(!det.organizer.isEmpty())CalUi.addRow(g3,plain("Organizer",det.organizer),16);
        CalUi.addRow(g3,plain("Invitees",String.valueOf(det.attendees.size())),16);
        for(String p:det.attendees){TextView n=CalUi.text(c,p,15,430,CalUi.LABEL2);n.setPadding(dp(16),dp(10),dp(16),dp(10));n.setSingleLine();n.setEllipsize(TextUtils.TruncateAt.END);CalUi.addRow(g3,n,16);}
      }
      if(!det.notes.trim().isEmpty()){
        LinearLayout g4=CalUi.group(c,CalUi.PAGE_CELL);col.addView(g4);
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(12),dp(16),dp(14));
        box.addView(CalUi.text(c,"Notes",13,520,CalUi.LABEL2));
        TextView n=CalUi.text(c,det.notes.trim(),16,430,CalUi.LABEL);n.setPadding(0,dp(6),0,0);n.setLineSpacing(0,1.18f);n.setTextIsSelectable(true);n.setLinkTextColor(CalUi.BLUE);
        Linkify.addLinks(n,Linkify.WEB_URLS|Linkify.EMAIL_ADDRESSES|Linkify.PHONE_NUMBERS);box.addView(n);CalUi.addRow(g4,box,16);
      }
    }
    if(cal!=null&&!writable){
      LinearLayout note=new LinearLayout(c);note.setPadding(dp(20),0,dp(20),dp(24));note.setGravity(Gravity.TOP);
      ImageView lock=new ImageView(c);lock.setImageDrawable(CalUi.icon("lock",CalUi.LABEL2));LinearLayout.LayoutParams ll=new LinearLayout.LayoutParams(dp(16),dp(16));ll.rightMargin=dp(8);ll.topMargin=dp(1);note.addView(lock,ll);
      String msg=cal.mirror()?"This calendar is copied from iCloud by Glint and is read-only on this phone. Change it on your iPhone, iPad, Mac or at icloud.com; Glint brings the change here at its next sync (every 30 minutes).":"“"+cal.name+"” is read-only.";
      note.addView(CalUi.text(c,msg,13,430,CalUi.LABEL2),new LinearLayout.LayoutParams(0,-2,1));col.addView(note);
    }
    if(writable&&det!=null){
      LinearLayout g5=CalUi.group(c,CalUi.PAGE_CELL);col.addView(g5);
      TextView del=CalUi.text(c,"Delete Event",17,450,CalUi.RED);del.setGravity(Gravity.CENTER);del.setMinHeight(dp(48));del.setBackground(CalUi.cellBg(CalUi.PAGE_CELL));del.setOnClickListener(v->confirmDelete());CalUi.addRow(g5,del,0);
    }
    edit.setVisibility(writable&&det!=null?VISIBLE:INVISIBLE);
    post(()->{int side=Math.max(navLeft.getWidth(),navRight.getWidth())+dp(4);navTitle.setPadding(side,0,side,0);});
  }
  LinearLayout plain(String label,String value){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(16),0);r.setMinimumHeight(dp(48));
    TextView l=CalUi.text(a,label,17,430,CalUi.LABEL);l.setSingleLine();r.addView(l,new LinearLayout.LayoutParams(-2,-2));
    View sp=new View(a);r.addView(sp,new LinearLayout.LayoutParams(0,1,1));
    TextView v=CalUi.text(a,value,17,430,CalUi.LABEL2);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);v.setTag("value");v.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams vl=new LinearLayout.LayoutParams(-2,-2);vl.leftMargin=dp(12);r.addView(v,vl);r.setContentDescription(label+", "+value);return r;
  }

  void edit(){
    if(det==null)return;
    CalStore.Draft d=CalStore.draftOf(det,ev);
    a.withWrite(()->{
      if(a.sheet!=null)return;
      CalEdit e=new CalEdit(a,d,ev);
      e.onSaved=()->{
        if(d.wasRecurring||d.cal!=d.originalCal){if(a.top()==this)a.pop();return;}
        ev.allDay=d.allDay;ev.title=d.title;ev.location=d.location;
        if(d.allDay){ev.begin=CalStore.utcMidnight(CalStore.dayOf(d.start));ev.end=CalStore.utcMidnight(CalStore.dayOf(d.end)+1);}else{ev.begin=d.start;ev.end=d.end;}
        CalStore.place(ev,CalStore.zone());refresh();
      };
      e.onDeleted=()->{if(a.top()==this)a.pop();};
      e.open();
    });
  }
  void confirmDelete(){
    if(det==null)return;CalStore.Draft d=CalStore.draftOf(det,ev);
    java.util.function.IntConsumer go=scope->a.withWrite(()->a.store.delete(d,scope,err->{if(err!=null){a.alert("Couldn't Delete Event",err);return;}Haptics.confirm(this);if(a.top()==this)a.pop();}));
    if(d.wasRecurring)CalUi.actionSheet(a.overlay,"This is a repeating event.",new String[]{"Delete This Event Only","Delete All Future Events"},-2,a.insetBottom,i->{if(i>=0)go.accept(i==0?CalStore.THIS:CalStore.FUTURE);});
    else CalUi.actionSheet(a.overlay,"Are you sure you want to delete this event?",new String[]{"Delete Event"},0,a.insetBottom,i->{if(i==0)go.accept(CalStore.ALL);});
  }
}
