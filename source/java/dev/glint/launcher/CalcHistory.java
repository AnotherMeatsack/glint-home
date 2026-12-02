package dev.glint.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Calculator history: the last 100 results, kept on the phone in SharedPreferences, shown in a card sheet that slides
 * up over the calculator (which shrinks back behind it) and drags down to dismiss.
 */
final class CalcHistory {
  private CalcHistory(){}
  static final String PREFS="calculator";static final int CAP=100;

  static final class Entry{final String expr,result,plain;final long time;Entry(String e,String r,String p,long t){expr=e;result=r;plain=p;time=t;}}

  static ArrayList<Entry> load(Context c){
    ArrayList<Entry> out=new ArrayList<>();
    try{
      JSONArray a=new JSONArray(c.getSharedPreferences(PREFS,0).getString("history","[]"));
      for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);out.add(new Entry(o.optString("e"),o.optString("r"),o.optString("v"),o.optLong("t")));}
    }catch(Exception ignored){}
    return out;
  }
  static void add(Context c,String expr,String result,String plain){
    ArrayList<Entry> list=load(c);
    list.add(0,new Entry(expr,result,plain,System.currentTimeMillis()));
    while(list.size()>CAP)list.remove(list.size()-1);
    save(c,list);
  }
  static void clear(Context c){save(c,new ArrayList<>());}
  static void save(Context c,ArrayList<Entry> list){
    try{
      JSONArray a=new JSONArray();
      for(Entry e:list){JSONObject o=new JSONObject();o.put("e",e.expr);o.put("r",e.result);o.put("v",e.plain);o.put("t",e.time);a.put(o);}
      c.getSharedPreferences(PREFS,0).edit().putString("history",a.toString()).apply();
    }catch(Exception ignored){}
  }

  interface Host{
    void stack(float t);
    int insetTop();int insetBottom();
    void pick(Entry e);
    void sheetClosed();
  }

  /** The history card. Colours come from the calculator's palette so it follows light and dark. */
  static final class Sheet extends FrameLayout {
    final Host host;final View scrim;final LinearLayout panel,body;final BounceScroll scroll;final Spring prog;final float d;
    final int bg,ink,ink2,accent,sep,press;boolean closing,dragging;float downY,startP;VelocityTracker vt;

    Sheet(Context c,Host host,boolean dark,int accent){
      super(c);this.host=host;this.accent=accent;d=c.getResources().getDisplayMetrics().density;setClickable(true);
      bg=dark?0xFF1C1C1E:0xFFF2F2F7;ink=dark?0xFFFFFFFF:0xFF000000;ink2=dark?0x99EBEBF5:0x993C3C43;sep=dark?0xFF38383A:0xFFC6C6C8;press=dark?0xFF2C2C2E:0xFFE5E5EA;
      scrim=new View(c);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);
      GradientDrawable g=new GradientDrawable();g.setColor(bg);float r=12*d;g.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});panel.setBackground(g);panel.setClipToOutline(true);
      FrameLayout head=new FrameLayout(c);
      View grabber=new View(c);GradientDrawable gg=new GradientDrawable();gg.setColor(dark?0x66EBEBF5:0x4D3C3C43);gg.setCornerRadius(3*d);grabber.setBackground(gg);
      head.addView(grabber,new LayoutParams(dp(36),dp(5),Gravity.CENTER_HORIZONTAL|Gravity.TOP){{topMargin=dp(6);}});
      TextView clear=button("Clear",false);clear.setOnClickListener(v->{Haptics.confirm(v);clear(c);fill();});
      head.addView(clear,new LayoutParams(-2,dp(56),Gravity.START|Gravity.CENTER_VERTICAL));
      TextView title=Glint.text(c,"History",17,620,ink);title.setGravity(Gravity.CENTER);
      head.addView(title,new LayoutParams(-2,dp(56),Gravity.CENTER));
      TextView done=button("Done",true);done.setOnClickListener(v->close());
      head.addView(done,new LayoutParams(-2,dp(56),Gravity.END|Gravity.CENTER_VERTICAL));
      panel.addView(head,new LinearLayout.LayoutParams(-1,dp(56)));
      scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);scroll.setOverScrollMode(OVER_SCROLL_NEVER);
      body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
      panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
      addView(panel,new LayoutParams(-1,-1));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.45f,0.9f});
      fill();
    }
    int dp(float v){return Math.round(v*d);}
    TextView button(String s,boolean bold){
      TextView t=Glint.text(getContext(),s,17,bold?620:430,accent);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(dp(16),0,dp(16),0);t.setContentDescription(s);
      t.setOnTouchListener((v,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:v.setAlpha(0.35f);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:v.animate().alpha(1).setDuration(220).start();break;}return false;});
      return t;
    }

    void fill(){
      body.removeAllViews();Context c=getContext();
      ArrayList<Entry> list=load(c);
      if(list.isEmpty()){
        TextView none=Glint.text(c,"No History",17,520,ink2);none.setGravity(Gravity.CENTER);none.setPadding(0,dp(140),0,dp(40));
        body.addView(none,new LinearLayout.LayoutParams(-1,-2));return;
      }
      String section=null;
      for(Entry e:list){
        String s=sectionOf(e.time);
        if(!s.equals(section)){
          section=s;TextView h=Glint.text(c,s,13,600,ink2);h.setPadding(dp(20),dp(section.equals(sectionOf(list.get(0).time))?6:22),dp(20),dp(6));
          body.addView(h,new LinearLayout.LayoutParams(-1,-2));
        }
        body.addView(row(e));
      }
      body.setPadding(0,0,0,host.insetBottom()+dp(30));
    }
    String sectionOf(long t){
      if(DateUtils.isToday(t))return "Today";
      if(DateUtils.isToday(t+DateUtils.DAY_IN_MILLIS))return "Yesterday";
      return DateUtils.formatDateTime(getContext(),t,DateUtils.FORMAT_SHOW_DATE|DateUtils.FORMAT_ABBREV_MONTH);
    }
    View row(Entry e){
      Context c=getContext();
      LinearLayout r=new LinearLayout(c){
        final Paint line=new Paint();{setWillNotDraw(false);line.setColor(sep);}
        @Override protected void onDraw(Canvas cv){cv.drawRect(dp(20),getHeight()-Math.max(1,d*0.33f),getWidth(),getHeight(),line);}
      };
      r.setOrientation(LinearLayout.VERTICAL);r.setGravity(Gravity.END);r.setPadding(dp(20),dp(10),dp(20),dp(10));
      TextView ex=Glint.text(c,e.expr,15,420,ink2);ex.setGravity(Gravity.END);ex.setSingleLine();ex.setEllipsize(TextUtils.TruncateAt.START);Glint.numerals(ex);
      TextView res=Glint.text(c,e.result,30,320,ink);res.setGravity(Gravity.END);res.setSingleLine();res.setEllipsize(TextUtils.TruncateAt.START);Glint.numerals(res);
      r.addView(ex,new LinearLayout.LayoutParams(-1,-2));r.addView(res,new LinearLayout.LayoutParams(-1,-2){{topMargin=dp(2);}});
      r.setContentDescription(e.expr+" equals "+e.result);
      r.setOnClickListener(v->{Haptics.tick(v);host.pick(e);close();});
      r.setOnTouchListener((v,ev)->{switch(ev.getActionMasked()){case MotionEvent.ACTION_DOWN:v.setBackgroundColor(press);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:v.postDelayed(()->v.setBackgroundColor(0),120);break;}return false;});
      return r;
    }

    void insets(){LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=host.insetTop()+dp(10);panel.setLayoutParams(lp);body.setPadding(0,0,0,host.insetBottom()+dp(30));}
    void apply(float p){
      float h=Math.max(1,getHeight()>0?getHeight():getRootView().getHeight());
      panel.setTranslationY((1-p)*h);scrim.setBackgroundColor(Color.argb((int)(90*Math.max(0,Math.min(1,p))),0,0,0));host.stack(p);
    }
    void open(FrameLayout overlay){
      overlay.addView(this,new LayoutParams(-1,-1));insets();
      if(!StudioMotion.enabled(getContext())){post(()->prog.snap(1));return;}
      apply(0);post(()->{apply(0);prog.to(1);});
    }
    void close(){
      if(closing)return;closing=true;
      prog.tune(new float[]{0.34f,1f}).to(0,()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);host.stack(0);host.sheetClosed();});
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{
          if(vt!=null)vt.addMovement(e);float dy=e.getRawY()-downY;
          if(dy>ViewConfiguration.get(getContext()).getScaledTouchSlop()&&!scroll.canScrollVertically(-1)&&e.getY()>panel.getTop()+panel.getTranslationY()){
            dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;return true;
          }
          return false;
        }
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging){
        // The header has no scroller: a drag that starts there moves the sheet too.
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downY=e.getRawY();startP=prog.value;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return true;}
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&e.getRawY()-downY>ViewConfiguration.get(getContext()).getScaledTouchSlop()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;}
        else return super.onTouchEvent(e);
      }
      if(vt!=null)vt.addMovement(e);float h=Math.max(1,getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.15f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          float v=0;if(vt!=null){vt.computeCurrentVelocity(1000);v=vt.getYVelocity();}dragging=false;
          if(v>900*d||prog.value<0.7f){prog.velocity=-v/h;close();}else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);
          return true;
        }
      }
      return true;
    }
  }
}
