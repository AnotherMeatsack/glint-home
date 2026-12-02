package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

/**
 * The places list: a card per place with a miniature of its sky, its local time, temperature, condition and high/low.
 * Tap to open; swipe left to delete; touch and hold, then drag, to reorder ("My Location" stays first). The search
 * field finds cities through Open-Meteo's geocoding (only the typed text is sent); a result opens a preview to add.
 */
final class WeatherList extends FrameLayout {
  interface Host{
    ArrayList<WeatherData.Place> places();WeatherData.Forecast forecast(WeatherData.Place p);WeatherData.Units units();
    void pick(int index);void removed(WeatherData.Place p);void reordered(int from,int to);void preview(WeatherData.Place p);void setFahrenheit(boolean f);
  }

  final Host host;final float d;final BounceScroll scroll;final LinearLayout column,list,results,titleRow;final EditText search;final TextView cancel,empty,unitF,unitC;
  final ArrayList<Row> rows=new ArrayList<>();boolean showing;int insetTop,insetBottom;Row revealed;
  final Runnable runSearch=this::doSearch;

  WeatherList(Context c,Host host){
    super(c);this.host=host;d=c.getResources().getDisplayMetrics().density;setBackgroundColor(0xFF000000);setVisibility(GONE);setClickable(true);
    scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);
    column=new LinearLayout(c);column.setOrientation(LinearLayout.VERTICAL);
    // Takes the default focus, so the search field (and its keyboard) only activates when touched.
    column.setFocusableInTouchMode(true);column.setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
    scroll.addView(column,new ScrollView.LayoutParams(-1,-2));addView(scroll,new LayoutParams(-1,-1));

    titleRow=new LinearLayout(c);titleRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView title=Glint.text(c,"Weather",34,720,Glint.INK);title.setAccessibilityHeading(true);titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout units=new LinearLayout(c);GradientDrawable ub=new GradientDrawable();ub.setColor(0xFF1C1C1F);ub.setCornerRadius(16*d);units.setBackground(ub);int up=Math.round(3*d);units.setPadding(up,up,up,up);
    unitF=unit(c,"°F",true);unitC=unit(c,"°C",false);units.addView(unitF);units.addView(unitC);
    titleRow.addView(units);
    column.addView(titleRow,lp(0,8));

    LinearLayout sr=new LinearLayout(c);sr.setGravity(Gravity.CENTER_VERTICAL);
    search=new EditText(c);Glint.style(search,17,500,Glint.INK);search.setHint("Search for a city");search.setHintTextColor(0x80FFFFFF);search.setSingleLine();
    search.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_FILTER);
    GradientDrawable sb=new GradientDrawable();sb.setColor(0xFF1C1C1F);sb.setCornerRadius(11*d);search.setBackground(sb);
    android.graphics.drawable.Drawable mag=Glyphs.make(c,"search",0x99FFFFFF);int ms=Math.round(18*d);mag.setBounds(0,0,ms,ms);search.setCompoundDrawables(mag,null,null,null);search.setCompoundDrawablePadding(Math.round(8*d));
    search.setPadding(Math.round(10*d),0,Math.round(10*d),0);search.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
    sr.addView(search,new LinearLayout.LayoutParams(0,Math.round(40*d),1));
    cancel=Glint.text(c,"Cancel",17,520,Glint.INK);cancel.setPadding(Math.round(14*d),Math.round(8*d),0,Math.round(8*d));cancel.setVisibility(GONE);cancel.setOnClickListener(v->endSearch());sr.addView(cancel);
    column.addView(sr,lp(4,14));

    list=new LinearLayout(c);list.setOrientation(LinearLayout.VERTICAL);list.setClipChildren(false);column.addView(list,lp(0,0));
    results=new LinearLayout(c);results.setOrientation(LinearLayout.VERTICAL);results.setVisibility(GONE);column.addView(results,lp(0,0));
    empty=Glint.text(c,"",15,500,0x99FFFFFF);empty.setGravity(Gravity.CENTER);empty.setPadding(0,Math.round(24*d),0,0);results.addView(empty);
    TextView credit=Glint.text(c,"Weather data by Open-Meteo.com",12,520,0x66FFFFFF);credit.setGravity(Gravity.CENTER);column.addView(credit,lp(18,0));
    column.setClipChildren(false);

    search.setOnFocusChangeListener((v,has)->{if(has)beginSearch();});
    search.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int a,int b,int k){}
      @Override public void onTextChanged(CharSequence s,int a,int b,int k){removeCallbacks(runSearch);postDelayed(runSearch,320);}
      @Override public void afterTextChanged(Editable e){}
    });
    search.setOnEditorActionListener((v,id,e)->{removeCallbacks(runSearch);doSearch();hideKeyboard();return true;});
  }

  LinearLayout.LayoutParams lp(int topDp,int bottomDp){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(Math.round(16*d),Math.round(topDp*d),Math.round(16*d),Math.round(bottomDp*d));return p;}
  TextView unit(Context c,String s,boolean f){
    TextView t=Glint.text(c,s,15,640,Glint.INK);t.setGravity(Gravity.CENTER);t.setMinWidth(Math.round(44*d));t.setPadding(Math.round(8*d),Math.round(5*d),Math.round(8*d),Math.round(5*d));
    t.setOnClickListener(v->{if(host.units().f!=f){Haptics.tick(v);host.setFahrenheit(f);unitsChanged();}});return t;
  }
  void unitsChanged(){
    boolean f=host.units().f;
    for(TextView t:new TextView[]{unitF,unitC}){boolean on=(t==unitF)==f;GradientDrawable b=new GradientDrawable();b.setCornerRadius(13*d);b.setColor(on?0xFF3A3A3F:0);t.setBackground(b);t.setTextColor(on?Glint.INK:0x99FFFFFF);t.setSelected(on);}
    for(Row r:rows)r.face.bind();
  }

  void insets(int t,int b){insetTop=t;insetBottom=b;column.setPadding(0,t+Math.round(8*d),0,b+Math.round(24*d));}

  void show(boolean animate){
    showing=true;setVisibility(VISIBLE);bringToFront();refresh();unitsChanged();column.requestFocus();
    if(animate&&StudioMotion.enabled(getContext())){Spring.on(this,Spring.ALPHA).snapQuiet(0);Spring.on(this,Spring.SCALE).snapQuiet(1.06f);Spring.to(this,Spring.ALPHA,1,Spring.SNAPPY);Spring.to(this,Spring.SCALE,1,Spring.STANDARD);}
    else{setAlpha(1);setScaleX(1);setScaleY(1);}
  }
  void hide(boolean animate){
    showing=false;endSearch();
    if(animate&&StudioMotion.enabled(getContext())){Spring.to(this,Spring.SCALE,1.06f,Spring.SNAPPY);Spring.on(this,Spring.ALPHA).tune(Spring.SNAPPY).to(0,()->{if(!showing)setVisibility(GONE);});}
    else setVisibility(GONE);
  }

  /** Rebuilds the cards from the host's places. */
  void refresh(){
    list.removeAllViews();rows.clear();revealed=null;
    ArrayList<WeatherData.Place> ps=host.places();
    for(int i=0;i<ps.size();i++){Row r=new Row(getContext(),ps.get(i));rows.add(r);list.addView(r,rowLp());}
  }
  LinearLayout.LayoutParams rowLp(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.round(116*d));p.bottomMargin=Math.round(10*d);return p;}
  void updated(WeatherData.Place p){for(Row r:rows)if(r.place==p)r.face.bind();}

  // ---------------- search ----------------

  void beginSearch(){
    if(cancel.getVisibility()==VISIBLE)return;
    cancel.setVisibility(VISIBLE);titleRow.setVisibility(GONE);list.setVisibility(GONE);results.setVisibility(VISIBLE);empty.setText("");
    StudioMotion.enter(cancel,1);
  }
  void endSearch(){
    removeCallbacks(runSearch);WeatherData.searches.incrementAndGet();
    search.setText("");search.clearFocus();column.requestFocus();hideKeyboard();
    cancel.setVisibility(GONE);titleRow.setVisibility(VISIBLE);list.setVisibility(VISIBLE);results.setVisibility(GONE);
    while(results.getChildCount()>1)results.removeViewAt(1);
  }
  void hideKeyboard(){InputMethodManager im=getContext().getSystemService(InputMethodManager.class);if(im!=null)im.hideSoftInputFromWindow(search.getWindowToken(),0);}
  void doSearch(){
    String q=search.getText().toString();
    if(q.trim().length()<2){while(results.getChildCount()>1)results.removeViewAt(1);empty.setText("");return;}
    empty.setText("Searching…");
    WeatherData.search(q,found->{
      if(cancel.getVisibility()!=VISIBLE)return;
      while(results.getChildCount()>1)results.removeViewAt(1);
      empty.setText(found.isEmpty()?"No results":"");empty.setVisibility(found.isEmpty()?VISIBLE:GONE);
      for(WeatherData.Place p:found){
        LinearLayout row=new LinearLayout(getContext());row.setOrientation(LinearLayout.VERTICAL);row.setPadding(Math.round(4*d),Math.round(12*d),Math.round(4*d),Math.round(12*d));
        row.addView(Glint.text(getContext(),p.name,17,600,Glint.INK));
        if(!p.region.isEmpty()){TextView r=Glint.text(getContext(),p.region,14,500,0x99FFFFFF);r.setPadding(0,Math.round(3*d),0,0);row.addView(r);}
        row.setContentDescription(p.name+", "+p.region);
        row.setOnClickListener(v->{Haptics.tick(v);hideKeyboard();host.preview(p);});StudioMotion.press(row,0.98f);
        results.addView(row);
        View hr=new View(getContext());hr.setBackgroundColor(0x24FFFFFF);results.addView(hr,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(0.6f*d))));
      }
    });
  }

  // ---------------- reordering ----------------

  int dragFrom=-1,dragTo=-1;float stride;
  void dragStart(Row r){dragFrom=rows.indexOf(r);dragTo=dragFrom;stride=r.getHeight()+Math.round(10*d);}
  void dragMove(Row r,float dy){
    r.setTranslationY(dy);
    int t=Math.max(1,Math.min(rows.size()-1,dragFrom+Math.round(dy/stride)));
    if(t!=dragTo){
      dragTo=t;Haptics.tick(r);
      for(int k=0;k<rows.size();k++){
        Row o=rows.get(k);if(o==r)continue;
        float shift=dragFrom<dragTo&&k>dragFrom&&k<=dragTo?-stride:dragFrom>dragTo&&k>=dragTo&&k<dragFrom?stride:0;
        Spring.on(o,Spring.Y).tune(Spring.SNAPPY).to(shift);
      }
    }
  }
  void drop(Row r){
    Haptics.drop(r);
    int from=dragFrom,to=dragTo;dragFrom=dragTo=-1;
    final float[] before=new float[rows.size()];final Row[] order=rows.toArray(new Row[0]);
    for(int i=0;i<order.length;i++){before[i]=order[i].getTop()+order[i].getTranslationY();Spring.on(order[i],Spring.Y).stop();}
    if(from>=0&&to>=0&&from!=to){Row moved=rows.remove(from);rows.add(to,moved);host.reordered(from,to);list.removeAllViews();for(Row x:rows)list.addView(x,rowLp());}
    list.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
      @Override public boolean onPreDraw(){
        list.getViewTreeObserver().removeOnPreDrawListener(this);
        for(int i=0;i<order.length;i++){Row x=order[i];Spring.on(x,Spring.Y).snapQuiet(before[i]-x.getTop());Spring.on(x,Spring.Y).tune(Spring.RELEASE).to(0);}
        return true;
      }
    });
    list.requestLayout();
    Spring.to(r,Spring.SCALE,1,Spring.RELEASE);r.setElevation(0);r.setTranslationZ(0);
  }

  // ---------------- a place card ----------------

  final class Row extends FrameLayout {
    final WeatherData.Place place;final Face face;final View del;final int slop;
    float downX,downY,startTx,reveal;int mode;boolean moved;
    final Runnable lift=this::lift;
    Row(Context c,WeatherData.Place p){
      super(c);place=p;slop=ViewConfiguration.get(c).getScaledTouchSlop();reveal=84*d;setClipChildren(false);
      del=new View(c){
        final Paint t=WeatherCards.ink(c,13,640,0xFFFFFFFF);final android.graphics.drawable.Drawable trash=Glyphs.make(c,"trash",0xFFFFFFFF);
        {t.setTextAlign(Paint.Align.CENTER);}
        @Override protected void onDraw(Canvas cv){
          float w=getWidth(),cx=w-reveal/2f,cy=getHeight()/2f;int s=Math.round(22*d);trash.setBounds(Math.round(cx-s/2f),Math.round(cy-s),Math.round(cx+s/2f),Math.round(cy));trash.draw(cv);
          cv.drawText("Delete",cx,cy+18*d,t);
        }
      };
      GradientDrawable db=new GradientDrawable();db.setColor(0xFFFF3B30);db.setCornerRadius(16*d);del.setBackground(db);del.setAlpha(0);
      addView(del,new LayoutParams(-1,-1));
      face=new Face(c,p);addView(face,new LayoutParams(-1,-1));
      setContentDescription(null);
    }
    boolean deletable(){return !place.here;}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){return true;}
    @Override public boolean onTouchEvent(MotionEvent e){
      float rx=e.getRawX(),ry=e.getRawY();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
          downX=rx;downY=ry;startTx=face.getTranslationX();mode=0;moved=false;
          if(revealed!=null&&revealed!=this){revealed.settle(0);revealed=null;}
          if(deletable())postDelayed(lift,420);
          Spring.on(face,Spring.SCALE).tune(Spring.PRESS).to(0.985f);
          return true;
        case MotionEvent.ACTION_MOVE:{
          float dx=rx-downX,dy=ry-downY;
          if(mode==2){dragMove(this,dy);return true;}
          if(mode==1){float tx=startTx+dx;if(tx>0)tx=tx*0.2f;face.setTranslationX(tx);del.setAlpha(Math.min(1,-tx/(reveal*0.6f)));return true;}
          if(!moved&&Math.hypot(dx,dy)>slop){
            moved=true;removeCallbacks(lift);Spring.on(face,Spring.SCALE).tune(Spring.RELEASE).to(1);
            if(deletable()&&Math.abs(dx)>Math.abs(dy)){mode=1;getParent().requestDisallowInterceptTouchEvent(true);}
          }
          return true;
        }
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          removeCallbacks(lift);boolean up=e.getActionMasked()==MotionEvent.ACTION_UP;
          if(mode!=2)Spring.on(face,Spring.SCALE).tune(Spring.RELEASE).to(1);
          if(mode==2){drop(this);mode=0;return true;}
          if(mode==1){float tx=face.getTranslationX();if(tx<-getWidth()*0.6f)delete();else if(tx<-reveal*0.5f){settle(-reveal);revealed=this;}else settle(0);mode=0;return true;}
          if(up&&!moved){
            if(startTx<-1){float lx=e.getX();if(lx>getWidth()-reveal)delete();else{settle(0);revealed=null;}}
            else{playSoundEffect(SoundEffectConstants.CLICK);host.pick(rows.indexOf(this));}
          }
          return true;
        }
      }
      return true;
    }
    void lift(){
      if(moved||!deletable())return;mode=2;getParent().requestDisallowInterceptTouchEvent(true);Haptics.pick(this);
      setTranslationZ(12*d);Spring.on(face,Spring.SCALE).snapQuiet(1);Spring.to(this,Spring.SCALE,1.03f,Spring.SNAPPY);dragStart(this);
    }
    void settle(float tx){Spring.on(face,Spring.X).tune(Spring.RELEASE).to(tx);Spring.to(del,Spring.ALPHA,tx<0?1:0,Spring.SNAPPY);}
    void delete(){
      Haptics.confirm(this);revealed=null;
      Spring.on(face,Spring.X).tune(Spring.SNAPPY).to(-getWidth()*1.1f);
      Spring.on(this,Spring.ALPHA).tune(Spring.SNAPPY).to(0,()->{if(rows.remove(this)){list.removeView(this);host.removed(place);}});
    }
  }

  /** The card face: a still of the place's sky and its reading. */
  final class Face extends View {
    final WeatherData.Place place;final Paint sky=new Paint(),puff=new Paint(Paint.ANTI_ALIAS_FLAG),drop,name,sub,temp,cond,hl,star;final Path clip=new Path();final RectF r=new RectF();
    final WeatherSky.State st=new WeatherSky.State();final int[] pal=new int[6];
    String nameT="",subT="",tempT="",condT="",hlT="";boolean has;
    Face(Context c,WeatherData.Place p){
      super(c);place=p;
      name=WeatherCards.ink(c,23,700,0xFFFFFFFF);sub=WeatherCards.ink(c,14,600,0xE6FFFFFF);temp=WeatherCards.ink(c,52,260,0xFFFFFFFF);cond=WeatherCards.ink(c,14.5f,600,0xE6FFFFFF);hl=WeatherCards.ink(c,14.5f,600,0xE6FFFFFF);
      temp.setTextAlign(Paint.Align.RIGHT);hl.setTextAlign(Paint.Align.RIGHT);
      for(Paint q:new Paint[]{name,sub,temp,cond,hl})q.setShadowLayer(4*d,0,1*d,0x33000000);
      drop=WeatherCards.stroke(c,1.2f,0x59FFFFFF);star=WeatherCards.fill(0xCCFFFFFF);
      setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),16*d);}});setClipToOutline(true);
      bind();
    }
    void bind(){
      WeatherData.Forecast f=host.forecast(place);WeatherData.Units u=host.units();has=f!=null&&f.valid();
      nameT=place.title();
      if(has){
        long now=System.currentTimeMillis();
        WeatherSky.describe(st,f.code,f.cloud,now,place.lat,place.lon,f.day,f.wind,f.dir);
        int t=f.today();tempT=u.deg(f.temp);condT=WeatherData.words(f.code,f.day);hlT="H:"+u.deg(f.dMax[t])+"  L:"+u.deg(f.dMin[t]);
        int m=f.localMinutes();subT=place.here?place.name:u.clock(m);
        setContentDescription(nameT+(place.here&&!place.name.isEmpty()?", "+place.name:"")+". "+tempT+", "+condT+". "+hlT.replace("H:","High ").replace("L:","low ")+".");
      }else{WeatherSky.describe(st,2,40,System.currentTimeMillis(),place.lat,place.lon,true,0,0);tempT="—";condT="Updating…";hlT="";subT=place.here?place.name:place.region;setContentDescription(nameT+", updating");}
      WeatherSky.palette(st,pal);shade();invalidate();
    }
    void shade(){if(getHeight()==0)return;sky.setShader(new LinearGradient(0,0,0,getHeight(),pal[0],pal[1],Shader.TileMode.CLAMP));
      puff.setShader(new RadialGradient(0,0,100,new int[]{(pal[2]&0x00FFFFFF)|0xCC000000,(pal[2]&0x00FFFFFF)|0x55000000,pal[2]&0x00FFFFFF},new float[]{0,0.5f,1},Shader.TileMode.CLAMP));}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){shade();}
    void puff(Canvas c,float x,float y,float rad,float alpha){puff.setAlpha((int)(255*alpha));c.save();c.translate(x,y);c.scale(rad/100f,rad/100f*0.55f);c.drawCircle(0,0,100,puff);c.restore();}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight();c.drawRect(0,0,w,h,sky);
      if(st.stars>0.2f)for(int i=0;i<18;i++){float x=WeatherSky.hash(i*1.7f)*w,y=WeatherSky.hash(i*3.3f+1)*h*0.8f;star.setAlpha((int)(200*st.stars*WeatherSky.hash(i*5.1f)));c.drawCircle(x,y,0.9f*d,star);}
      if(st.cloud>0.15f){float a=Math.min(0.8f,0.25f+0.5f*st.cloud);puff(c,w*0.18f,h*0.15f,w*0.28f,a);puff(c,w*0.62f,h*0.05f,w*0.34f,a*0.9f);puff(c,w*0.9f,h*0.35f,w*0.22f,a*0.7f);if(st.cloud>0.8f){puff(c,w*0.4f,h*0.45f,w*0.4f,a*0.6f);}}
      if(st.rain>0.05f){int n=(int)(14+20*st.rain);for(int i=0;i<n;i++){float x=WeatherSky.hash(i*1.31f)*w,y=WeatherSky.hash(i*7.7f)*h;c.drawLine(x,y,x-2*d,y+10*d,drop);}}
      if(st.snow>0.05f){int n=(int)(12+18*st.snow);for(int i=0;i<n;i++){float x=WeatherSky.hash(i*2.31f)*w,y=WeatherSky.hash(i*5.9f)*h;star.setAlpha(220);c.drawCircle(x,y,1.6f*d,star);}}
      float p=16*d;
      c.drawText(nameT,p,p+22*d,name);
      if(!subT.isEmpty())c.drawText(subT,p,p+42*d,sub);
      c.drawText(condT,p,h-p,cond);
      c.drawText(tempT,w-p+2*d,p+46*d,temp);
      c.drawText(hlT,w-p,h-p,hl);
    }
  }
}
