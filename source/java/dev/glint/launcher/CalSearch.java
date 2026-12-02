package dev.glint.launcher;

import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.List;

/** Search: a field in the bar, results by date below (titles, places, notes and guests; about a year back, two ahead). */
final class CalSearch extends CalPage {
  final EditText field;final BounceScroll scroll;final LinearLayout list;final TextView empty;String query="";
  final Runnable run=this::runSearch;

  CalSearch(CalAppActivity a){
    super(a);setBackgroundColor(CalUi.BG);
    scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
    chrome(scroll,scroll);nav.material(1);
    LinearLayout box=new LinearLayout(a);box.setGravity(Gravity.CENTER_VERTICAL);box.setBackground(CalUi.round(CalUi.FILL2,dp(18)));box.setPadding(dp(10),0,dp(10),0);
    ImageView g=new ImageView(a);g.setImageDrawable(CalUi.icon("search",CalUi.LABEL2));box.addView(g,new LinearLayout.LayoutParams(dp(18),dp(18)));
    field=new EditText(a);Glint.style(field,17,430,CalUi.LABEL);field.setHint("Search");field.setHintTextColor(CalUi.LABEL2);field.setBackground(null);field.setSingleLine();field.setPadding(dp(8),0,0,0);
    field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);field.setInputType(InputType.TYPE_CLASS_TEXT);
    GradientDrawable cur=new GradientDrawable();cur.setColor(CalUi.RED);cur.setSize(dp(2),dp(22));try{field.setTextCursorDrawable(cur);}catch(Exception ignored){}
    box.addView(field,new LinearLayout.LayoutParams(0,-1,1));
    TextView cancel=CalUi.barButton(a,"Cancel",false,a::pop);
    LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(16),0,dp(6),0);
    row.addView(box,new LinearLayout.LayoutParams(0,dp(38),1));row.addView(cancel);
    nav.addView(row,new LayoutParams(-1,dp(NAV),Gravity.BOTTOM));navTitle.setVisibility(GONE);
    field.addTextChangedListener(new CalEdit.Watch(()->{query=field.getText().toString().trim();removeCallbacks(run);postDelayed(run,query.isEmpty()?0:220);}));
    field.setOnEditorActionListener((v,id,e)->{a.hideKeyboard();return true;});
    empty=CalUi.text(a,"",17,500,CalUi.LABEL2);empty.setGravity(Gravity.CENTER);
    scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{if(Math.abs(y-oy)>2&&y>0)a.hideKeyboard();});
  }
  @Override boolean allowBackFrom(float x){return x<dp(28)||!field.hasFocus();}
  @Override void insets(int top,int bottom){super.insets(top,bottom);list.setPadding(0,top+dp(NAV)+dp(4),0,Math.max(bottom,a.ime)+dp(30));}
  @Override void onShown(){field.requestFocus();postDelayed(()->a.getSystemService(InputMethodManager.class).showSoftInput(field,0),120);}

  void runSearch(){
    String q=query;
    if(q.isEmpty()){list.removeAllViews();return;}
    a.store.search(q,res->{if(q.equals(query))show(res);});
  }
  void show(List<CalStore.Ev> res){
    list.removeAllViews();
    if(res.isEmpty()){empty.setText("No Results");list.addView(empty,new LinearLayout.LayoutParams(-1,dp(160)));return;}
    int lastDay=Integer.MIN_VALUE;int today=CalStore.today();int n=0;
    for(CalStore.Ev e:res){
      if(++n>400)break;
      if(e.startDay!=lastDay){lastDay=e.startDay;
        TextView h=CalUi.text(a,(e.startDay==today?"Today  ":"")+CalText.day("EEEEMMMMdyyyy",e.startDay),15,680,e.startDay==today?CalUi.RED:CalUi.LABEL);
        h.setPadding(dp(16),dp(9),dp(16),dp(9));h.setBackgroundColor(CalUi.dark?0xFF1C1C1E:0xFFF2F2F7);list.addView(h);}
      list.addView(row(e));
    }
  }
  View row(CalStore.Ev e){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),dp(10),dp(16),dp(10));r.setMinimumHeight(dp(58));
    LinearLayout times=new LinearLayout(a);times.setOrientation(LinearLayout.VERTICAL);times.setGravity(Gravity.END);
    if(e.allDay)times.addView(CalUi.text(a,"all-day",13,450,CalUi.LABEL2));
    else{TextView t1=CalUi.text(a,CalText.time(a,e.begin),14,520,CalUi.LABEL);t1.setGravity(Gravity.END);times.addView(t1);TextView t2=CalUi.text(a,CalText.time(a,e.end),13,450,CalUi.LABEL2);t2.setGravity(Gravity.END);times.addView(t2);}
    r.addView(times,new LinearLayout.LayoutParams(dp(76),-2));
    View bar=new View(a);bar.setBackground(CalUi.round(e.color,dp(2)));LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(dp(4),dp(38));bl.leftMargin=dp(12);bl.rightMargin=dp(12);r.addView(bar,bl);
    LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);
    TextView t=CalUi.text(a,e.title,16,600,CalUi.LABEL);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
    if(!e.location.isEmpty()){TextView l=CalUi.text(a,e.location,13.5f,450,CalUi.LABEL2);l.setSingleLine();l.setEllipsize(TextUtils.TruncateAt.END);words.addView(l);}
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setBackground(CalUi.cellBg(CalUi.BG));r.setOnClickListener(v->{a.hideKeyboard();a.openEvent(e);});
    r.setContentDescription(e.title+", "+CalText.day("EEEEMMMMd",e.startDay)+(e.allDay?", all-day":", "+CalText.time(a,e.begin)));
    return r;
  }
}
