package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/**
 * New Event / Edit Event: iPhone's sheet with title and location, all-day, starts and ends with inline date and time
 * pickers that open under their row, repeat, calendar, alert and notes. Saving a repeating event asks whether the
 * change is for this occurrence or the ones that follow; cancelling with changes asks first.
 */
final class CalEdit extends CalPage.Sheet {
  final CalStore.Draft dr,original;final CalStore.Ev ev;final boolean isNew;Runnable onSaved,onDeleted;
  EditText title,location,notes;CalUi.Switch allDay;TextView sDate,sTime,eDate,eTime;Expander sPick,ePick;View repeatRow,calRow,alertRow;
  int open;long timedStart,timedEnd;boolean saving;

  CalEdit(CalAppActivity a,CalStore.Draft draft,CalStore.Ev ev){
    super(a,draft.eventId<0?"New Event":"Edit Event");this.dr=draft;this.original=draft.copy();this.ev=ev;isNew=draft.eventId<0;
    timedStart=dr.allDay?CalStore.at(CalStore.dayOf(dr.start),9*60):dr.start;timedEnd=dr.allDay?timedStart+3600000L:dr.end;
    action(isNew?"Add":"Done",this::save);
    Context c=a;int cell=CalUi.SHEET_CELL;
    // Title & location
    LinearLayout g1=CalUi.group(c,cell);body.addView(g1);
    title=field(isNew?"Title":"Title",dr.title,false);location=field("Location or Video Call",dr.location,false);
    CalUi.addRow(g1,wrap(title),16);CalUi.addRow(g1,wrap(location),16);
    title.addTextChangedListener(new Watch(()->{dr.title=title.getText().toString();validate();}));location.addTextChangedListener(new Watch(()->dr.location=location.getText().toString()));
    // Times
    LinearLayout g2=CalUi.group(c,cell);body.addView(g2);
    LinearLayout adRow=row("All-day");allDay=new CalUi.Switch(c,dr.allDay,this::setAllDay);allDay.setContentDescription("All-day");adRow.addView(allDay);CalUi.addRow(g2,adRow,16);
    sDate=pill(()->toggle(1));sTime=pill(()->toggle(2));eDate=pill(()->toggle(3));eTime=pill(()->toggle(4));
    LinearLayout sRow=row("Starts");sRow.addView(sDate);sRow.addView(sTime);CalUi.addRow(g2,sRow,16);
    sPick=new Expander(c);g2.addView(sPick,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout eRow=row("Ends");eRow.addView(eDate);eRow.addView(eTime);CalUi.addRow(g2,eRow,16);
    ePick=new Expander(c);g2.addView(ePick,new LinearLayout.LayoutParams(-1,-2));
    // Repeat, calendar, alert
    LinearLayout g3=CalUi.group(c,cell);body.addView(g3);
    repeatRow=CalUi.valueRow(c,cell,"Repeat",CalText.repeatLabel(dr.rrule),this::repeatMenu);CalUi.addRow(g3,repeatRow,16);
    LinearLayout g4=CalUi.group(c,cell);body.addView(g4);
    calRow=CalUi.valueRow(c,cell,"Calendar","",this::calendarMenu);CalUi.addRow(g4,calRow,16);
    LinearLayout g5=CalUi.group(c,cell);body.addView(g5);
    alertRow=CalUi.valueRow(c,cell,"Alert",CalText.alertLabel(dr.alert,dr.allDay),this::alertMenu);CalUi.addRow(g5,alertRow,16);
    // Notes
    LinearLayout g6=CalUi.group(c,cell);body.addView(g6);
    notes=field("Notes",dr.notes,true);notes.setMinHeight(a.dp(110));notes.setGravity(Gravity.TOP|Gravity.START);CalUi.addRow(g6,wrap(notes),16);
    notes.addTextChangedListener(new Watch(()->dr.notes=notes.getText().toString()));
    if(!isNew){
      LinearLayout g7=CalUi.group(c,cell);body.addView(g7);
      TextView del=CalUi.text(c,"Delete Event",17,450,CalUi.RED);del.setGravity(Gravity.CENTER);del.setMinHeight(a.dp(48));del.setBackground(CalUi.cellBg(cell));del.setOnClickListener(v->confirmDelete());
      CalUi.addRow(g7,del,0);
    }
    refreshTimes();refreshCal();validate();
    if(isNew)post(()->{title.requestFocus();a.getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(title,0);});
  }

  // ---- building blocks -----------------------------------------------------------------------------------------
  EditText field(String hint,String text,boolean multi){
    EditText e=new EditText(a);Glint.style(e,17,430,CalUi.LABEL);e.setHint(hint);e.setHintTextColor(CalUi.LABEL3);e.setBackground(null);e.setText(text);
    e.setPadding(0,a.dp(13),0,a.dp(13));e.setHighlightColor(CalUi.alpha(CalUi.RED,0.3f));
    GradientDrawable cur=new GradientDrawable();cur.setColor(CalUi.RED);cur.setSize(a.dp(2),a.dp(22));try{e.setTextCursorDrawable(cur);}catch(Exception ignored){}
    if(multi){e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);e.setSingleLine(false);}
    else{e.setSingleLine();e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);e.setImeOptions(EditorInfo.IME_ACTION_NEXT);}
    e.setOnFocusChangeListener((v,has)->{if(has)closePickers();});
    return e;
  }
  View wrap(View v){LinearLayout r=new LinearLayout(a);r.setPadding(a.dp(16),0,a.dp(16),0);r.addView(v,new LinearLayout.LayoutParams(-1,-2));return r;}
  LinearLayout row(String label){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(a.dp(16),a.dp(6),a.dp(12),a.dp(6));r.setMinimumHeight(a.dp(50));
    TextView l=CalUi.text(a,label,17,430,CalUi.LABEL);l.setSingleLine();r.addView(l,new LinearLayout.LayoutParams(0,-2,1));return r;
  }
  TextView pill(Runnable run){
    TextView t=CalUi.text(a,"",17,450,CalUi.LABEL);t.setGravity(Gravity.CENTER);t.setPadding(a.dp(11),a.dp(7),a.dp(11),a.dp(7));t.setBackground(CalUi.round(CalUi.FILL2,a.dp(8)));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=a.dp(6);t.setLayoutParams(lp);t.setOnClickListener(v->{Haptics.tick(v);run.run();});CalUi.pressFade(t);return t;
  }
  static final class Watch implements TextWatcher{final Runnable r;Watch(Runnable r){this.r=r;}public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}public void afterTextChanged(Editable e){r.run();}}

  /** A container whose height springs open to fit its picker, clipping it while it moves. */
  static final class Expander extends FrameLayout {
    float t;final Spring s;
    Expander(Context c){super(c);setClipChildren(true);setClipToPadding(true);s=new Spring(this,0,v->{t=Math.max(0,v);requestLayout();for(int i=0;i<getChildCount();i++)getChildAt(i).setAlpha(Math.max(0,Math.min(1,v*1.4f-0.2f)));},0.002f).tune(new float[]{0.42f,1f});}
    @Override protected void onMeasure(int w,int h){super.onMeasure(w,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));int full=getMeasuredHeight();setMeasuredDimension(getMeasuredWidth(),Math.round(full*Math.min(1,t)));}
    @Override protected void onLayout(boolean ch,int l,int tp,int r,int b){for(int i=0;i<getChildCount();i++){View v=getChildAt(i);v.layout(0,0,r-l,v.getMeasuredHeight());}}
    void show(View content){removeAllViews();addView(content,new LayoutParams(-1,-2));s.to(1);}
    void hide(){s.to(0,()->{if(t<=0.01f)removeAllViews();});}
  }

  // ---- times ---------------------------------------------------------------------------------------------------
  void toggle(int which){a.hideKeyboard();if(open==which){closePickers();return;}openPicker(which);}
  void closePickers(){if(open==0)return;open=0;sPick.hide();ePick.hide();refreshTimes();}
  void openPicker(int which){
    boolean start=which<=2;Expander target=start?sPick:ePick,other=start?ePick:sPick;other.hide();
    View content;
    if(which==1||which==3){
      int day=CalStore.dayOf(start?dr.start:dr.end);
      content=new CalPickers.DateGrid(a,day,picked->{if(start)setStartDay(picked);else setEndDay(picked);});
    }else{
      long t=start?dr.start:dr.end;
      content=CalPickers.time(a,CalStore.minuteOf(t),CalText.h24(a),min->{if(start)setStartMinute(min);else setEndMinute(min);});
    }
    LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);box.addView(CalUi.hairline(a,CalUi.SEP));
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,-2);cl.topMargin=a.dp(4);cl.bottomMargin=a.dp(6);box.addView(content,cl);
    open=which;target.show(box);refreshTimes();
  }
  void setStartDay(int day){long dur=dr.end-dr.start;int min=CalStore.minuteOf(dr.start);dr.start=dr.allDay?CalStore.dayStart(day):CalStore.at(day,min);moveEnd(dur);}
  void setStartMinute(int min){long dur=dr.end-dr.start;dr.start=CalStore.at(CalStore.dayOf(dr.start),min);moveEnd(dur);}
  void moveEnd(long dur){
    if(dr.allDay){int days=Math.max(0,CalStore.dayOf(dr.start+dur)-CalStore.dayOf(dr.start));dr.end=CalStore.dayStart(CalStore.dayOf(dr.start)+Math.max(0,Math.round(dur/86400000f)));}
    else dr.end=dr.start+Math.max(0,dur);
    if(!dr.allDay){timedStart=dr.start;timedEnd=dr.end;}refreshTimes();validate();
  }
  void setEndDay(int day){dr.end=dr.allDay?CalStore.dayStart(day):CalStore.at(day,CalStore.minuteOf(dr.end));if(!dr.allDay)timedEnd=dr.end;refreshTimes();validate();}
  void setEndMinute(int min){dr.end=CalStore.at(CalStore.dayOf(dr.end),min);timedEnd=dr.end;refreshTimes();validate();}
  void setAllDay(boolean on){
    closePickers();
    if(on){timedStart=dr.start;timedEnd=dr.end;dr.allDay=true;dr.start=CalStore.dayStart(CalStore.dayOf(dr.start));dr.end=CalStore.dayStart(CalStore.dayOf(dr.end));
      if(!contains(CalText.ALERTS_ALLDAY,dr.alert))dr.alert=-1000;}
    else{dr.allDay=false;int sd=CalStore.dayOf(dr.start),ed=CalStore.dayOf(dr.end);dr.start=CalStore.at(sd,CalStore.minuteOf(timedStart));dr.end=CalStore.at(ed,CalStore.minuteOf(timedEnd));if(dr.end<=dr.start)dr.end=dr.start+3600000L;
      if(!contains(CalText.ALERTS_TIMED,dr.alert))dr.alert=-1000;}
    CalUi.setValue(alertRow,CalText.alertLabel(dr.alert,dr.allDay));refreshTimes();validate();
  }
  static boolean contains(int[] a,int v){for(int x:a)if(x==v)return true;return false;}
  boolean valid(){return dr.allDay?CalStore.dayOf(dr.end)>=CalStore.dayOf(dr.start):dr.end>=dr.start;}
  void refreshTimes(){
    sDate.setText(CalText.fmt("MMMdyyyy",dr.start));eDate.setText(CalText.fmt("MMMdyyyy",dr.end));sTime.setText(CalText.time(a,dr.start));eTime.setText(CalText.time(a,dr.end));
    sTime.setVisibility(dr.allDay?View.GONE:View.VISIBLE);eTime.setVisibility(dr.allDay?View.GONE:View.VISIBLE);
    boolean bad=!valid();
    TextView[] ps={sDate,sTime,eDate,eTime};
    for(int i=0;i<4;i++){TextView p=ps[i];boolean on=open==i+1;p.setTextColor(on?CalUi.RED:(bad&&i>=2?CalUi.RED:CalUi.LABEL));
      p.setPaintFlags(bad&&i>=2?p.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG:p.getPaintFlags()&~Paint.STRIKE_THRU_TEXT_FLAG);}
    sDate.setContentDescription("Starts "+sDate.getText());sTime.setContentDescription("Start time "+sTime.getText());eDate.setContentDescription("Ends "+eDate.getText());eTime.setContentDescription("End time "+eTime.getText());
  }
  void validate(){boolean ok=valid()&&!saving;right.setEnabled(ok);right.setAlpha(ok?1f:0.35f);}

  // ---- menus ---------------------------------------------------------------------------------------------------
  void repeatMenu(){
    a.hideKeyboard();ArrayList<CalUi.Item> it=new ArrayList<>();int cur=CalText.preset(dr.rrule);
    for(int i=0;i<CalText.REPEAT_LABELS.length;i++){final int k=i;it.add(new CalUi.Item(CalText.REPEAT_LABELS[i],()->{
      String rule=CalText.REPEAT_RULES[k];
      if(original.rrule!=null&&CalText.preset(original.rrule)==k)rule=original.rrule;   // keep the event's own form of the same rule
      dr.rrule=rule;CalUi.setValue(repeatRow,CalText.repeatLabel(rule));}).check(cur==i));if(i==0)it.add(CalUi.Item.divider());}
    if(cur<0){it.add(CalUi.Item.divider());it.add(new CalUi.Item("Custom",()->{}).check(true));}
    CalUi.menu(a.overlay,repeatRow,it,240);
  }
  void calendarMenu(){
    a.hideKeyboard();ArrayList<CalUi.Item> it=new ArrayList<>();
    if(dr.wasRecurring&&!isNew){a.banner("A repeating event stays in its calendar");}
    String lastSource=null;
    for(CalStore.Cal c:a.store.writable()){
      if(!c.source().equals(lastSource)&&lastSource!=null)it.add(CalUi.Item.divider());lastSource=c.source();
      it.add(new CalUi.Item(c.name,()->{dr.cal=c.id;refreshCal();}).check(c.id==dr.cal).dot(c.color));
    }
    if(it.isEmpty())return;CalUi.menu(a.overlay,calRow,it,260);
  }
  void refreshCal(){CalStore.Cal c=a.store.cal(dr.cal);CalUi.setValue(calRow,c==null?"":c.name);
    TextView v=calRow.findViewWithTag("value");if(v!=null&&c!=null){CalUi.Dot dot=new CalUi.Dot(c.color);int s=a.dp(11);dot.setBounds(0,0,s,s);v.setCompoundDrawables(dot,null,null,null);v.setCompoundDrawablePadding(a.dp(7));}
    calRow.setEnabled(!(dr.wasRecurring&&!isNew));calRow.setAlpha(dr.wasRecurring&&!isNew?0.55f:1f);}
  void alertMenu(){
    a.hideKeyboard();ArrayList<CalUi.Item> it=new ArrayList<>();int[] opts=dr.allDay?CalText.ALERTS_ALLDAY:CalText.ALERTS_TIMED;
    boolean found=false;for(int o:opts)if(o==dr.alert)found=true;
    for(int i=0;i<opts.length;i++){final int m=opts[i];it.add(new CalUi.Item(CalText.alertLabel(m,dr.allDay),()->{dr.alert=m;CalUi.setValue(alertRow,CalText.alertLabel(m,dr.allDay));}).check(m==dr.alert));if(i==0)it.add(CalUi.Item.divider());}
    if(!found){it.add(CalUi.Item.divider());it.add(new CalUi.Item(CalText.alertLabel(dr.alert,dr.allDay),()->{}).check(true));}
    CalUi.menu(a.overlay,alertRow,it,270);
  }

  // ---- save, cancel, delete ------------------------------------------------------------------------------------
  @Override boolean dirty(){return !dr.same(original);}
  @Override void requestClose(){
    if(saving)return;
    if(!dirty()){close();return;}
    a.hideKeyboard();
    CalUi.actionSheet(a.overlay,isNew?"Are you sure you want to discard this new event?":"Are you sure you want to discard your changes?",new String[]{"Discard Changes"},0,a.insetBottom,i->{if(i==0)close();else prog.tune(new float[]{0.4f,0.9f}).to(1);});
  }
  void save(){
    if(!valid()||saving)return;a.hideKeyboard();
    if(dr.title.trim().isEmpty())dr.title="New Event";
    if(!isNew&&!dirty()){close();return;}
    if(!isNew&&dr.wasRecurring){
      boolean ruleChanged=!java.util.Objects.equals(dr.rrule,original.rrule);
      String[] opts=ruleChanged?new String[]{"Save for Future Events"}:new String[]{"Save for This Event Only","Save for Future Events"};
      CalUi.actionSheet(a.overlay,"This is a repeating event.",opts,-1,a.insetBottom,i->{if(i<0)return;commit(ruleChanged?CalStore.FUTURE:i==0?CalStore.THIS:CalStore.FUTURE);});
      return;
    }
    commit(CalStore.ALL);
  }
  void commit(int scope){
    saving=true;validate();
    a.store.save(dr,scope,err->{saving=false;validate();
      if(err!=null){a.alert("Couldn't Save Event",err);return;}
      Haptics.confirm(this);close();if(onSaved!=null)onSaved.run();
    });
  }
  void confirmDelete(){
    a.hideKeyboard();
    if(original.wasRecurring)CalUi.actionSheet(a.overlay,"This is a repeating event.",new String[]{"Delete This Event Only","Delete All Future Events"},-2,a.insetBottom,i->{if(i>=0)delete(i==0?CalStore.THIS:CalStore.FUTURE);});
    else CalUi.actionSheet(a.overlay,"Are you sure you want to delete this event?",new String[]{"Delete Event"},0,a.insetBottom,i->{if(i==0)delete(CalStore.ALL);});
  }
  void delete(int scope){
    saving=true;validate();
    a.store.delete(original,scope,err->{saving=false;validate();if(err!=null){a.alert("Couldn't Delete Event",err);return;}Haptics.confirm(this);close();if(onDeleted!=null)onDeleted.run();});
  }
  @Override void insets(){super.insets();post(()->{View f=findFocus();if(f!=null&&a.ime>0){Rect r=new Rect();f.getDrawingRect(r);r.bottom+=a.dp(24);f.requestRectangleOnScreen(r,false);}});}
}
