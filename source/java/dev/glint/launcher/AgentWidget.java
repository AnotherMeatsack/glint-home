package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import android.text.TextUtils;

/** A small live workspace, with explicit controls that remain usable in the 178dp stack. */
class AgentWidget extends FrameLayout {
  final HomeActivity h;final TextView[] tabs=new TextView[AgentWorkspace.PROVIDERS.length];final TextView title,summary,state,peek,reply,keep;final AgentUsage usage;final Signal signal;
  final ScrollView reading;
  final TextView wrappedReply;
  String readingKey="";
  String signature="";AgentWorkspace.Item item;
  AgentWidget(HomeActivity h){
    super(h);this.h=h;LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
    int verticalInset=dp(getResources().getConfiguration().fontScale>=1.5f?4:12);
    LinearLayout body=Today.column(h);body.setPadding(dp(15),verticalInset,dp(15),verticalInset);addView(body,new LayoutParams(-1,-1));
    LinearLayout providers=Today.row(h);
    for(int k=0;k<tabs.length;k++){final String p=AgentWorkspace.PROVIDERS[k];TextView t=Glint.text(h,AgentWorkspace.name(p),11.5f,650,Glint.INK3);t.setGravity(Gravity.CENTER);t.setMaxLines(1);t.setPadding(dp(5),0,dp(5),0);t.setContentDescription("Show "+AgentWorkspace.name(p)+" workspace");t.setOnClickListener(v->{h.workspace().latest(p);refresh();Haptics.tick(v);});tabs[k]=t;LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,textHeight(t,25,4),1);if(k>0)lp.leftMargin=dp(4);providers.addView(t,lp);}
    body.addView(providers);
    LinearLayout status=Today.row(h);signal=new Signal(h);status.addView(signal,new LinearLayout.LayoutParams(dp(19),dp(17)));
    state=Glint.text(h,"",10.5f,600,Glint.INK2);state.setMaxLines(1);state.setEllipsize(TextUtils.TruncateAt.END);LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(0,textHeight(state,19,2),1);sl.leftMargin=dp(5);status.addView(state,sl);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,textHeight(state,19,2));sp.topMargin=dp(5);body.addView(status,sp);
    LinearLayout excerpt=Today.column(h);
    reading=Today.fitted(h,excerpt);reading.setVerticalFadingEdgeEnabled(false);
    body.addView(reading,new LinearLayout.LayoutParams(-1,0,1));
    title=new PausedMarquee(h);Glint.style(title,16,680,Glint.INK);title.setLineSpacing(0,1.04f);excerpt.addView(title);
    FrameLayout replyText=new FrameLayout(h);
    replyText.setPadding(0,dp(2),0,dp(2));excerpt.addView(replyText);
    wrappedReply=Glint.text(h,"",12,450,Glint.INK2);
    wrappedReply.setVisibility(INVISIBLE);
    wrappedReply.setOnClickListener(v->open(false));
    replyText.addView(wrappedReply,new LayoutParams(-1,-2));
    summary=new PausedMarquee(h);Glint.style(summary,12,450,Glint.INK2);
    replyText.addView(summary,new LayoutParams(-1,-2));
    // The wrapped text determines the scroll range while the resting preview keeps its familiar marquee.
    reading.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
      if((y==0)==(oldY==0))return;
      wrappedReply.setVisibility(y==0?INVISIBLE:VISIBLE);
      summary.setVisibility(y==0?VISIBLE:INVISIBLE);
    });
    usage=new AgentUsage(h,true);body.addView(usage,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout actions=Today.row(h);peek=button("Peek",()->open(false));reply=button("Reply",()->open(true));keep=button("Keep",()->{if(item!=null){h.workspace().keep(item);refresh();}});
    for(TextView b:new TextView[]{peek,reply,keep}){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,textHeight(b,28,8),1);if(actions.getChildCount()>0)lp.leftMargin=dp(6);actions.addView(b,lp);}body.addView(actions);
    title.setOnClickListener(v->open(false));summary.setOnClickListener(v->open(false));refresh();
  }
  int dp(float n){return Glint.dp(h,n);}
  int textHeight(TextView v,int minimum,int padding){android.graphics.Paint.FontMetricsInt fm=v.getPaint().getFontMetricsInt();return Math.max(dp(minimum),fm.descent-fm.ascent+dp(padding));}
  TextView button(String text,Runnable run){TextView b=Glint.text(h,text,11.5f,620,Glint.INK);b.setGravity(Gravity.CENTER);b.setBackground(Glint.glass(h,14,0x20FFFFFF));b.setOnClickListener(v->{Haptics.tick(v);run.run();});return b;}
  void open(boolean compose){if(item!=null){h.workspace().select(item);h.show(new AgentPanel(h,compose));}}
  void refresh(){
    AgentWorkspace w=h.workspace();w.refresh();item=w.attention(w.selectedProvider());
    usage.setVisibility(w.phoneOnly()||getResources().getConfiguration().fontScale>=1.5f?GONE:VISIBLE);
    if(usage.getVisibility()==VISIBLE)usage.refresh();
    String sig=item.key+item.phase+item.title+item.body+item.activity+w.connected();
    state.setText(AgentWorkspace.name(item.provider)+" · "+item.phaseText()+" · "+item.source+(item.updated>0?" · "+Today.ago(item.updated):""));state.setTextColor(item.color());signal.set(item.running(),item.color());
    if(!sig.equals(signature)){
      signature=sig;title.setText(item.title);
      boolean hasActivity=item.running()&&!item.activity.isEmpty();
      summary.setText(hasActivity?item.activity:item.body);
      String full=item.body;
      if(hasActivity&&!item.activity.equals(full))full=full.isEmpty()?item.activity:item.activity+"\n"+full;
      wrappedReply.setText(full);
      if(!readingKey.equals(item.key)){readingKey=item.key;reading.scrollTo(0,0);}
      reply.setText("Reply");

    }
    boolean hasReply=!item.body.isEmpty()&&!item.phase.equals("empty"),kept=w.isKept(item);
    keep.setText(kept?"Kept":"Keep");keep.setEnabled(hasReply&&!kept);keep.setAlpha(hasReply?1:.4f);
    peek.setText(item.phase.equals("needs")&&!item.saved?"Review":"Peek");
    for(int k=0;k<tabs.length;k++){boolean on=item.provider.equals(AgentWorkspace.PROVIDERS[k]);if(!Boolean.valueOf(on).equals(tabs[k].getTag())){tabs[k].setTag(on);tabs[k].setSelected(on);tabs[k].setTextColor(on?Glint.INK:Glint.INK3);tabs[k].setBackground(on?Glint.glass(h,12.5f,0x30FFFFFF):null);}}
    setContentDescription(AgentWorkspace.name(item.provider)+". "+item.phaseText()+". "+item.title+". Peek, reply, or keep this update.");
  }
  boolean polling;
  boolean visibleForUpdates(){return h!=null&&h.resumed&&isAttachedToWindow()&&getWindowVisibility()==VISIBLE&&isShown()&&h.open.isEmpty()&&h.stackHome>=0&&Math.abs(h.homePos-h.stackHome)<.001f;}
  void syncUpdates(){
    boolean active=visibleForUpdates();if(active==polling)return;polling=active;removeCallbacks(tick);if(active)post(tick);
  }
  final Runnable tick=new Runnable(){public void run(){if(!visibleForUpdates()){polling=false;return;}refresh();postDelayed(this,1000);}};
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();syncUpdates();}
  @Override protected void onDetachedFromWindow(){polling=false;removeCallbacks(tick);super.onDetachedFromWindow();}
  @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);if(h!=null)syncUpdates();}
  @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(h!=null)syncUpdates();}
  static final class Signal extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);boolean running;int color=Glint.INK3;
    Signal(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void set(boolean r,int c){if(r!=running||c!=color){running=r;color=c;invalidate();}}
    @Override protected void onDraw(Canvas c){p.setColor(color);float d=getResources().getDisplayMetrics().density,cx=getWidth()/2f,cy=getHeight()/2f;
      if(!running){c.drawCircle(cx,cy,2.5f*d,p);return;}
      float t=android.os.SystemClock.uptimeMillis()/1000f;boolean motion=StudioMotion.enabled(getContext());
      for(int k=0;k<3;k++){float a=motion?0.5f+0.5f*(float)Math.sin(t*4.5f-k*0.8f):0.6f;float height=(3+a*7)*d;float x=cx+(k-1)*5*d;c.drawRoundRect(x-d,cy-height/2,x+d,cy+height/2,d,d,p);}if(motion&&isShown()&&getWindowVisibility()==VISIBLE&&hasWindowFocus())postInvalidateDelayed(33);
    }
  }
}
