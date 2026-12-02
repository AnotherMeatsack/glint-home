package dev.glint.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Provider-reported weekly allowance. */
final class AgentUsage extends LinearLayout {
  static final String[] PROVIDERS={"codex","claude"};
  static final long FRESH_MS=120_000L;
  static final long USAGE_HEARTBEAT_MS=40_000L;

  final HomeActivity h;
  final TextView[] labels=new TextView[2];
  final Meter[] bars=new Meter[2];

  AgentUsage(HomeActivity h){this(h,false);}

  AgentUsage(HomeActivity h,boolean compact){
    super(h);this.h=h;setBaselineAligned(false);if(!compact)setPadding(dp(20),0,dp(20),dp(8));
    for(int k=0;k<PROVIDERS.length;k++){
      LinearLayout tile=Today.column(h);
      if(!compact){tile.setPadding(dp(10),dp(7),dp(10),dp(7));tile.setBackground(Glint.glass(h,12,0x10FFFFFF));}
      else tile.setPadding(0,0,0,dp(3));
      labels[k]=Glint.text(h,"",11,580,Glint.INK2);
      labels[k].setSingleLine();
      labels[k].setEllipsize(TextUtils.TruncateAt.END);
      tile.addView(labels[k]);

      bars[k]=new Meter(h);
      LinearLayout.LayoutParams b=new LinearLayout.LayoutParams(-1,dp(3));
      b.topMargin=dp(compact?1:5);
      tile.addView(bars[k],b);
      final String provider=PROVIDERS[k];
      tile.setOnClickListener(v->h.show(new AllowanceSheet(h,provider)));
      LinearLayout.LayoutParams t=new LinearLayout.LayoutParams(0,-2,1);
      if(k>0)t.leftMargin=dp(8);
      addView(tile,t);
    }
    refresh();
  }

  int dp(float n){return Glint.dp(h,n);}

  static JSONObject readingIn(JSONObject state,String provider){
    JSONObject all=state.optJSONObject("allowances");
    JSONObject value=all==null?null:all.optJSONObject(provider);
    return value==null?new JSONObject():value;
  }

  static boolean valid(JSONObject r){return valid(r,System.currentTimeMillis());}

  static boolean valid(JSONObject r,long now){
    double p=r.optDouble("remainingPercent",Double.NaN);
    long checked=r.optLong("checkedAt");
    return Double.isFinite(p)&&p>=0&&p<=100&&r.optLong("resetsAt")>now&&checked>0&&checked<=now;
  }

  static boolean live(JSONObject reading,boolean connected,long now){
    return valid(reading,now)&&connected
      &&"live".equals(reading.optString("status"))&&now-reading.optLong("checkedAt")<FRESH_MS;
  }

  static boolean sourceConnected(AgentWorkspace w,JSONObject source,long now){
    if(source==w.state)return AgentWorkspace.freshConnection(source,now);
    long at=source.optLong("syncedAt");
    return source.optBoolean("connected")&&at>0&&at<=now&&now-at<USAGE_HEARTBEAT_MS;
  }

  static JSONObject source(AgentWorkspace w,String provider,long now){
    JSONObject full=readingIn(w.state,provider),usage=readingIn(w.usageState,provider);
    boolean fullLive=live(full,sourceConnected(w,w.state,now),now);
    boolean usageLive=live(usage,sourceConnected(w,w.usageState,now),now);
    if(fullLive!=usageLive)return usageLive?w.usageState:w.state;

    long fullCheck=valid(full,now)?full.optLong("checkedAt"):0;
    long usageCheck=valid(usage,now)?usage.optLong("checkedAt"):0;
    if(fullCheck!=usageCheck)return usageCheck>fullCheck?w.usageState:w.state;
    return w.usageState.optLong("syncedAt")>w.state.optLong("syncedAt")?w.usageState:w.state;
  }

  static JSONObject reading(AgentWorkspace w,String provider){
    return readingIn(source(w,provider,System.currentTimeMillis()),provider);
  }

  static boolean connected(AgentWorkspace w,long now){
    return sourceConnected(w,w.state,now)||sourceConnected(w,w.usageState,now);
  }

  static String percent(JSONObject r){return String.format(Locale.getDefault(),"%.0f%%",r.optDouble("remainingPercent"));}

  static void text(TextView view,String value){if(!TextUtils.equals(view.getText(),value))view.setText(value);}

  void refresh(){
    AgentWorkspace w=h.workspace();
    long now=System.currentTimeMillis();
    for(int k=0;k<PROVIDERS.length;k++){
      String provider=PROVIDERS[k];
      JSONObject source=source(w,provider,now),r=readingIn(source,provider);
      boolean valid=valid(r,now),live=live(r,sourceConnected(w,source,now),now);
      text(labels[k],AgentWorkspace.name(provider)+" · "+(valid?percent(r)+" left"+(live?"":" · saved"):"—"));
      ((View)labels[k].getParent()).setContentDescription(AgentWorkspace.name(provider)+" weekly allowance, "+(valid?percent(r)+" left, "+(live?"live":"saved"):"unavailable")+". Show allowance details");
      bars[k].set(valid?(float)r.optDouble("remainingPercent"):-1,live);
    }
  }


  static final class AllowanceSheet extends Overlay.Sheet {
    final TextView connection;
    final TextView[] values=new TextView[2],details=new TextView[2];
    final Meter[] meters=new Meter[2];
    final AgentWorkspace workspace;
    final String[] order;
    final Runnable tick=new Runnable(){
      @Override public void run(){
        if(closing||!isShown()||getWindowVisibility()!=VISIBLE)return;
        refresh();
        postDelayed(this,1000);
      }
    };

    AllowanceSheet(HomeActivity h,String selected){
      super(h,AgentWorkspace.name(selected)+" weekly allowance");
      order=selected.equals("claude")?new String[]{"claude","codex"}:PROVIDERS;
      workspace=h.workspace();
      connection=Glint.text(h,"",13,550,Glint.INK2);
      content.addView(connection);
      for(int k=0;k<PROVIDERS.length;k++){
        TextView name=Glint.text(h,AgentWorkspace.name(order[k]),16,650,Glint.INK);
        name.setPadding(0,Glint.dp(h,14),0,Glint.dp(h,6));
        content.addView(name);
        values[k]=Glint.text(h,"",25,720,Glint.INK);
        content.addView(values[k]);

        meters[k]=new Meter(h);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Glint.dp(h,5));
        lp.topMargin=Glint.dp(h,9);lp.bottomMargin=Glint.dp(h,9);
        content.addView(meters[k],lp);
        details[k]=Glint.text(h,"",13,450,Glint.INK2);
        details[k].setLineSpacing(0,1.15f);
        content.addView(details[k]);
      }
      refresh();
    }

    void refresh(){
      workspace.refresh();
      long now=System.currentTimeMillis();
      boolean online=connected(workspace,now);
      text(connection,online?"Mac connected":"Mac offline");
      for(int k=0;k<PROVIDERS.length;k++){
        String provider=order[k];
        JSONObject source=source(workspace,provider,now),r=readingIn(source,provider);
        boolean valid=valid(r,now),live=live(r,sourceConnected(workspace,source,now),now);
        text(values[k],valid?percent(r)+" left":"Unavailable");
        values[k].setTextColor(valid?Glint.INK:Glint.INK3);
        meters[k].set(valid?(float)r.optDouble("remainingPercent"):-1,live);
        String detail;
        if(valid){
          String reset=new SimpleDateFormat("EEE, MMM d 'at' h:mm a",Locale.getDefault()).format(new Date(r.optLong("resetsAt")));
          detail=(live?"Live":"Saved")+" · checked "+Today.relativeTime(r.optLong("checkedAt"))+"\nResets "+reset;
        }else if("expired".equals(r.optString("status"))||
                 (r.optLong("resetsAt")>0&&r.optLong("resetsAt")<=now)){
          detail="Reset passed · waiting for a new reading";
        }else{
          detail=online?r.optString("hint","Waiting for "+AgentWorkspace.name(provider)+" usage")
                       :"Reconnect your Mac for a reading";
        }
        text(details[k],detail);
      }
    }

    @Override public void onVisibilityAggregated(boolean visible){
      super.onVisibilityAggregated(visible);
      removeCallbacks(tick);
      if(visible)post(tick);
    }

    @Override protected void onDetachedFromWindow(){
      removeCallbacks(tick);
      super.onDetachedFromWindow();
    }
  }

  static final class Meter extends View {
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    float target=-1;
    float shown;
    boolean live;
    ValueAnimator animation;

    Meter(Context c){
      super(c);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void set(float remaining,boolean fresh){
      if(target==remaining&&live==fresh){
        if(animation!=null&&animation.isRunning()&&!StudioMotion.enabled(getContext()))snap();
        return;
      }
      target=remaining;
      live=fresh;
      update();
    }

    void snap(){
      cancel();
      shown=Math.max(0,target);
      invalidate();
    }

    void cancel(){
      if(animation==null)return;
      animation.cancel();
      animation=null;
    }

    void update(){
      if(!live||!isAttachedToWindow()||!isShown()||!StudioMotion.enabled(getContext())){
        snap();
        return;
      }
      cancel();
      if(shown==target){invalidate();return;}
      animation=ValueAnimator.ofFloat(shown,target);
      animation.setDuration(360);
      animation.setInterpolator(new DecelerateInterpolator());
      animation.addUpdateListener(a->{shown=(float)a.getAnimatedValue();invalidate();});
      animation.start();
    }

    @Override protected void onAttachedToWindow(){
      super.onAttachedToWindow();
      if(live)shown=0;
      update();
    }

    @Override protected void onDetachedFromWindow(){
      snap();
      super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c){
      float radius=getHeight()/2f;
      paint.setColor(0x24FFFFFF);
      c.drawRoundRect(0,0,getWidth(),getHeight(),radius,radius,paint);
      if(shown<=0)return;
      paint.setColor(!live?Glint.INK3:target<=10?Glint.UNAVAILABLE:Glint.SYNCED);
      c.drawRoundRect(0,0,getWidth()*shown/100f,getHeight(),radius,radius,paint);
    }
  }
}
