package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.text.*;
import android.text.format.DateFormat;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.time.*;
import java.util.*;

/** World Clock tab: cities with "Today, +3HRS" offsets, digital or analogue; add from a built-in list; swipe or Edit to delete. */
final class ClockWorld extends ClockNav.Page implements ClockActivity.Tab {
  final ClockActivity a;final ArrayList<String> cities;boolean editing,analog;final TextView editBtn;final TextView empty;
  final ArrayList<Row> rows=new ArrayList<>();final Handler h=new Handler(Looper.getMainLooper());boolean shown;
  final Runnable tick=new Runnable(){@Override public void run(){for(Row r:rows)r.update();long now=System.currentTimeMillis();h.postDelayed(this,analog?1000-now%1000:60_000-now%60_000+20);}};

  ClockWorld(ClockActivity a){
    super(a,a.p,"World Clock",true,a.p.bg);this.a=a;cities=ClockStore.cities(a);analog=ClockStore.analog(a);
    editBtn=ClockUi.barChip(a,p,"Edit",this::toggleEdit);left.addView(editBtn,new LinearLayout.LayoutParams(-2,Math.round(40*d)));
    ImageView more=ClockUi.barGlyph(a,p,"ellipsis","Display options",null);more.setOnClickListener(v->menu(v));
    LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(Math.round(40*d),Math.round(40*d));ml.rightMargin=Math.round(8*d);right.addView(more,ml);
    right.addView(ClockUi.barGlyph(a,p,"plus","Add city",this::pick),new LinearLayout.LayoutParams(Math.round(40*d),Math.round(40*d)));
    empty=ClockUi.text(a,"No World Clocks",24,600,p.label3);empty.setGravity(Gravity.CENTER);empty.setPadding(0,Math.round(180*d),0,0);
    rebuild();
  }
  @Override public View view(){return this;}
  @Override public void visible(boolean on){shown=on;h.removeCallbacks(tick);if(on){for(Row r:rows)r.update();h.post(tick);}else if(editing)toggleEdit();}

  void rebuild(){
    body.removeAllViews();rows.clear();
    if(cities.isEmpty()){body.addView(empty,new LinearLayout.LayoutParams(-1,-2));return;}
    body.addView(ClockUi.hairline(a,p,16));
    for(String key:cities){
      String[] city=ClockCities.find(key);if(city==null)continue;
      Row r=new Row(a,city,key);rows.add(r);
      ClockUi.SwipeRow sw=new ClockUi.SwipeRow(a,p,r,()->remove(key));r.swipe=sw;
      LinearLayout wrap=new LinearLayout(a);wrap.setOrientation(LinearLayout.VERTICAL);wrap.addView(sw,new LinearLayout.LayoutParams(-1,-2));wrap.addView(ClockUi.hairline(a,p,16));
      body.addView(wrap,new LinearLayout.LayoutParams(-1,-2));
      r.edit(editing,false);r.update();
    }
  }
  void remove(String key){cities.remove(key);ClockStore.saveCities(a,cities);rebuild();if(cities.isEmpty()&&editing)toggleEdit();}
  void toggleEdit(){editing=!editing;editBtn.setText(editing?"Done":"Edit");editBtn.setTextColor(editing?p.orange:p.label);for(Row r:rows)r.edit(editing,true);if(ClockUi.SwipeRow.open!=null)ClockUi.SwipeRow.open.close();}
  void menu(View anchor){
    ArrayList<ClockUi.Menu.Item> items=new ArrayList<>();
    items.add(new ClockUi.Menu.Item("Digital",!analog,()->setAnalog(false)));items.add(new ClockUi.Menu.Item("Analogue",analog,()->setAnalog(true)));
    new ClockUi.Menu(a,p,a.overlay,items).show(anchor);
  }
  void setAnalog(boolean v){if(v==analog)return;analog=v;ClockStore.setAnalog(a,v);rebuild();if(shown){h.removeCallbacks(tick);h.post(tick);}}

  static ZoneId zone(String id){try{return ZoneId.of(id);}catch(Exception e){if(id.equals("Europe/Kyiv"))return ZoneId.of("Europe/Kiev");return ZoneId.systemDefault();}}

  /** "Today, +3HRS", "Tomorrow, +9:30HRS", "Yesterday, −5HRS". */
  static String offsetText(ZonedDateTime there){
    ZonedDateTime here=ZonedDateTime.now();
    int mins=(there.getOffset().getTotalSeconds()-here.getOffset().getTotalSeconds())/60;
    int days=(int)(there.toLocalDate().toEpochDay()-here.toLocalDate().toEpochDay());
    String day=days==0?"Today":days>0?"Tomorrow":"Yesterday";
    int am=Math.abs(mins);String num=(am/60)+(am%60!=0?":"+String.format(Locale.US,"%02d",am%60):"");
    String unit=am==60?"HR":"HRS";
    return day+", "+(mins<0?"-":"+")+num+unit;
  }
  static String[] hm(Context c,ZonedDateTime t){
    if(DateFormat.is24HourFormat(c))return new String[]{String.format(Locale.getDefault(),"%02d:%02d",t.getHour(),t.getMinute()),""};
    int h=t.getHour()%12;if(h==0)h=12;return new String[]{String.format(Locale.getDefault(),"%d:%02d",h,t.getMinute()),t.getHour()<12?"AM":"PM"};
  }

  final class Row extends LinearLayout {
    final String[] city;final String key;final TextView offset,name,time,ampm;final Face face;final ImageView minus;final LinearLayout inner;ClockUi.SwipeRow swipe;float editShift;
    Row(Context c,String[] city,String key){
      super(c);this.city=city;this.key=key;setOrientation(HORIZONTAL);
      inner=new LinearLayout(c);inner.setGravity(Gravity.CENTER_VERTICAL);inner.setPadding(Math.round(16*d),Math.round(10*d),Math.round(16*d),Math.round(10*d));inner.setMinimumHeight(Math.round(92*d));
      minus=new ImageView(c);minus.setImageDrawable(glyphMinus());minus.setContentDescription("Delete "+city[0]);minus.setOnClickListener(v->{if(swipe!=null)swipe.reveal();});
      LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(Math.round(24*d),Math.round(24*d));ml.rightMargin=Math.round(14*d);inner.addView(minus,ml);minus.setVisibility(GONE);
      LinearLayout words=new LinearLayout(c);words.setOrientation(VERTICAL);
      offset=ClockUi.text(c,"",14,450,p.label2);offset.setSingleLine();words.addView(offset);
      name=ClockUi.text(c,city[0],24,500,p.label);name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.END);name.setPadding(0,Math.round(2*d),0,0);words.addView(name);
      inner.addView(words,new LayoutParams(0,-2,1));
      time=Glint.numerals(ClockUi.text(c,"",52,220,p.label));time.setSingleLine();
      ampm=ClockUi.text(c,"",26,300,p.label);ampm.setSingleLine();ampm.setPadding(Math.round(3*d),0,0,Math.round(6*d));
      LinearLayout clock=new LinearLayout(c);clock.setGravity(Gravity.BOTTOM);clock.addView(time);clock.addView(ampm);
      face=new Face(c);
      if(analog){inner.addView(face,new LayoutParams(Math.round(70*d),Math.round(70*d)));}else inner.addView(clock,new LayoutParams(-2,-2));
      addView(inner,new LayoutParams(-1,-2));
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    void update(){
      ZonedDateTime t=ZonedDateTime.now(zone(city[2]));String[] s=hm(getContext(),t);
      String off=offsetText(t);
      if(analog){offset.setText(off+" · "+s[0]+(s[1].isEmpty()?"":" "+s[1]));face.set(t);}
      else{offset.setText(off);time.setText(s[0]);ampm.setText(s[1]);ampm.setVisibility(s[1].isEmpty()?GONE:VISIBLE);}
      setContentDescription(city[0]+", "+s[0]+" "+s[1]+", "+off.replace("HRS"," hours").replace("HR"," hour"));
    }
    void edit(boolean on,boolean animate){
      minus.setVisibility(on?VISIBLE:GONE);
      if(animate&&StudioMotion.enabled(getContext())){inner.setTranslationX(on?-38*d:38*d);Spring.to(inner,Spring.X,0,Spring.STANDARD);}
    }
    android.graphics.drawable.Drawable glyphMinus(){ClockUi.Glyph g=new ClockUi.Glyph("minus.circle",p.red);g.knock=0xFFFFFFFF;return g;}
  }

  /** An analogue face; light by day, dark by night in that city. */
  final class Face extends View {
    ZonedDateTime t;final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),line=new Paint(Paint.ANTI_ALIAS_FLAG),num;
    Face(Context c){super(c);num=ClockUi.paint(c,9,600,0xFF000000);num.setTextAlign(Paint.Align.CENTER);line.setStrokeCap(Paint.Cap.ROUND);}
    void set(ZonedDateTime z){t=z;invalidate();}
    @Override protected void onDraw(Canvas c){
      if(t==null)return;float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)-1;boolean day=t.getHour()>=6&&t.getHour()<18;
      int bg=day?0xFFFFFFFF:0xFF1C1C1E,fg=day?0xFF000000:0xFFFFFFFF;
      fill.setColor(bg);c.drawCircle(cx,cy,r,fill);
      if(day&&!p.dark){line.setStyle(Paint.Style.STROKE);line.setStrokeWidth(d*0.7f);line.setColor(0x33000000);c.drawCircle(cx,cy,r,line);line.setStyle(Paint.Style.FILL);}
      num.setColor(fg);num.setTextSize(r*0.26f);
      for(int i=1;i<=12;i++){double ang=Math.PI*2*i/12-Math.PI/2;float x=cx+(float)Math.cos(ang)*r*0.74f,y=cy+(float)Math.sin(ang)*r*0.74f;c.drawText(String.valueOf(i),x,y-(num.descent()+num.ascent())/2,num);}
      float sec=t.getSecond(),min=t.getMinute()+sec/60f,hr=(t.getHour()%12)+min/60f;
      hand(c,cx,cy,hr/12f,r*0.48f,d*2.6f,fg);hand(c,cx,cy,min/60f,r*0.72f,d*2f,fg);
      if(analog)hand(c,cx,cy,sec/60f,r*0.8f,d*1f,p.orange);
      fill.setColor(fg);c.drawCircle(cx,cy,d*2.4f,fill);fill.setColor(p.orange);c.drawCircle(cx,cy,d*1.2f,fill);
    }
    void hand(Canvas c,float cx,float cy,float turn,float len,float w,int col){
      double ang=Math.PI*2*turn-Math.PI/2;line.setColor(col);line.setStrokeWidth(w);line.setStyle(Paint.Style.STROKE);
      c.drawLine(cx-(float)Math.cos(ang)*len*0.12f,cy-(float)Math.sin(ang)*len*0.12f,cx+(float)Math.cos(ang)*len,cy+(float)Math.sin(ang)*len,line);
    }
  }

  // ---------------- city picker ----------------
  void pick(){
    ClockNav.Sheet s=new ClockNav.Sheet(a,p,a);
    ClockNav.Page page=new ClockNav.Page(a,p,"Choose a City",false,s.sheetBg(p));
    page.right.addView(ClockUi.barText(a,"Cancel",p.orange,false,s::close));
    LinearLayout field=new LinearLayout(a);field.setGravity(Gravity.CENTER_VERTICAL);field.setBackground(ClockUi.round(p.fill,10*d));field.setPadding(Math.round(8*d),0,Math.round(8*d),0);
    ImageView sg=new ImageView(a);sg.setImageDrawable(new ClockUi.Glyph("search",p.label2));field.addView(sg,new LinearLayout.LayoutParams(Math.round(20*d),Math.round(20*d)));
    EditText q=new EditText(a);q.setBackground(null);q.setHint("Search");q.setHintTextColor(p.label2);q.setTextColor(p.label);q.setSingleLine();q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);q.setTypeface(Glint.inter(a));q.setTextSize(17);q.setPadding(Math.round(6*d),0,0,0);
    field.addView(q,new LinearLayout.LayoutParams(0,Math.round(38*d),1));
    LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(-1,Math.round(38*d));fl.leftMargin=fl.rightMargin=Math.round(16*d);fl.bottomMargin=Math.round(8*d);
    page.body.addView(field,fl);
    LinearLayout list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);page.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
    Runnable fill=()->{
      list.removeAllViews();String f=q.getText().toString().trim().toLowerCase(Locale.ROOT);
      String[][] all=ClockCities.ALL.clone();Arrays.sort(all,(x,y)->x[0].compareToIgnoreCase(y[0]));
      char section=0;int shown=0;
      for(String[] city:all){
        String key=city[0]+"|"+city[2];if(cities.contains(key))continue;
        if(!f.isEmpty()&&!fold(city[0]).contains(fold(f))&&!fold(city[1]).contains(fold(f)))continue;
        char first=Character.toUpperCase(fold(city[0]).charAt(0));
        if(f.isEmpty()&&first!=section){section=first;TextView hd=ClockUi.text(a,String.valueOf(first),15,700,p.label2);hd.setPadding(Math.round(16*d),Math.round(14*d),0,Math.round(4*d));list.addView(hd);}
        TextView row=ClockUi.text(a,city[0]+", "+city[1],17,430,p.label);row.setSingleLine();row.setEllipsize(TextUtils.TruncateAt.END);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Math.round(16*d),0,Math.round(16*d),0);row.setMinHeight(Math.round(46*d));row.setBackground(ClockUi.pressable(p));
        row.setOnClickListener(v->{Haptics.tick(v);cities.add(key);ClockStore.saveCities(a,cities);rebuild();s.close();});
        list.addView(row,new LinearLayout.LayoutParams(-1,-2));list.addView(ClockUi.hairline(a,p,16));shown++;
      }
      if(shown==0){TextView none=ClockUi.text(a,"No Results",19,600,p.label2);none.setGravity(Gravity.CENTER);none.setPadding(0,Math.round(80*d),0,0);list.addView(none,new LinearLayout.LayoutParams(-1,-2));}
      page.scroll.scrollTo(0,false);
    };
    q.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s1,int st,int c1,int af){}public void onTextChanged(CharSequence s1,int st,int b,int c1){}public void afterTextChanged(Editable e){fill.run();}});
    q.setOnEditorActionListener((v,id,ev)->{a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(),0);return true;});
    fill.run();
    page.insets(0,a.insetBottom);
    page.setOnApplyWindowInsetsListener((v,in)->{int ime=in.getInsets(WindowInsets.Type.ime()).bottom;page.insets(0,Math.max(a.insetBottom,ime));return in;});
    s.stack.root(page);a.openSheet(s);
  }
  static String fold(String s){return java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT);}
}
