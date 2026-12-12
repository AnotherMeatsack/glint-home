package dev.glint.launcher;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Disposable emulator only. Mount the real Photos glass bar alongside Clock without opening the library. */
public final class AppMotionCheck extends Instrumentation {
  volatile ClockActivity clock;
  PhotosUi.TabBar photos;
  LinearLayout strip;
  final TextView[] buttons=new TextView[5];
  int checks,clicks,selections;
  SharedPreferences appearance;

  @Override public void onCreate(Bundle args){super.onCreate(args);start();}
  @Override public void callActivityOnResume(Activity activity){
    super.callActivityOnResume(activity);
    if(activity instanceof ClockActivity)clock=(ClockActivity)activity;
  }
  void require(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
  void main(Runnable task){
    AtomicReference<Throwable> error=new AtomicReference<>();
    runOnMainSync(()->{try{task.run();}catch(Throwable t){error.set(t);}});
    if(error.get()!=null)throw new RuntimeException(error.get());
  }
  void await(BooleanSupplier condition,String message)throws Exception{
    boolean[] ready={false};
    for(int i=0;i<120;i++){
      main(()->ready[0]=condition.getAsBoolean());
      if(ready[0])break;
      Thread.sleep(40);
    }
    require(ready[0],message);
  }
  void event(View view,int action,float x){
    long now=SystemClock.uptimeMillis();
    MotionEvent e=MotionEvent.obtain(now,now,action,x*view.getWidth(),view.getHeight()*.5f,0);
    try{view.dispatchTouchEvent(e);}finally{e.recycle();}
  }
  // All three events share one main-thread task. The animated lens cannot reach its destination first.
  void swipe(View view,float start,float end,boolean cancel){
    event(view,MotionEvent.ACTION_DOWN,start);
    event(view,MotionEvent.ACTION_MOVE,end);
    event(view,cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,end);
  }
  void mount(){
    photos=new PhotosUi.TabBar(clock,null,new String[]{"Library","Collections"},new String[]{"library","collections"});
    photos.listener=(index,again)->selections++;
    clock.overlay.addView(photos,new FrameLayout.LayoutParams(Math.round(236*clock.d),Math.round(62*clock.d),Gravity.CENTER));
    strip=new LinearLayout(clock);
    String[] names={"Clock","Calendar","Notes","Mail","Browser"};
    for(int i=0;i<buttons.length;i++){
      TextView button=new TextView(clock);buttons[i]=button;
      button.setText(names[i]);button.setGravity(Gravity.CENTER);
      button.setTextColor(0xffffffff);button.setBackgroundColor(0xff243451);
      button.setOnClickListener(v->clicks++);
      strip.addView(button,new LinearLayout.LayoutParams(0,-1,1));
    }
    ClockUi.pressFade(buttons[0]);CalUi.pressFade(buttons[1]);NotesUi.pressFade(buttons[2]);
    MailViews.pressFade(buttons[3]);SafariViews.pressFade(buttons[4]);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,Math.round(48*clock.d),Gravity.TOP);
    lp.topMargin=clock.insetTop+Math.round(70*clock.d);
    clock.overlay.addView(strip,lp);
  }
  boolean allAlpha(float value){
    for(TextView b:buttons)if(Math.abs(b.getAlpha()-value)>.005f)return false;
    return true;
  }
  void checkTabs()throws Exception{
    main(()->{
      require(clock.current==0&&photos.selected==0,"Unexpected starting tab");
      require(clock.tabs.isShown()&&photos.isShown(),"Tab bars hidden");
      swipe(clock.tabs,.12f,.88f,false);swipe(photos,.24f,.76f,false);
      require(clock.current==3&&clock.tabs.spring.target==3,"Clock chose trailing lens");
      require(photos.selected==1&&photos.pill.target==1&&selections==1,"Photos chose trailing lens");
      require(clock.tabs.spring.stiffness<400,"Clock kept stiff drag spring");
      swipe(clock.tabs,.88f,.12f,true);swipe(photos,.76f,.24f,true);
      require(clock.current==3&&clock.tabs.spring.target==3&&!clock.tabs.lifted,"Clock cancel changed tab");
      require(photos.selected==1&&photos.pill.target==1&&!photos.lifted&&selections==1,"Photos cancel changed tab");
      swipe(clock.tabs,.88f,.62f,false);swipe(photos,.76f,.24f,false);
      require(clock.current==2&&photos.selected==0&&selections==2,"Reversal lost");
    });
    await(()->!clock.tabs.spring.running&&!photos.pill.running,"Tab movement did not finish");
    main(()->{
      require(clock.tabs.pos==2&&photos.pillX==0,"Tab missed target");
      require(clock.tabs.row.getChildAt(2).isSelected(),"Missing Clock selection state");
      View second=((ViewGroup)photos.getChildAt(0)).getChildAt(1);
      require(second.performClick()&&photos.selected==1&&selections==3,"Photos accessibility click failed");
    });
  }
  void checkButtons()throws Exception{
    main(()->{
      for(View button:buttons){
        require(button.isShown()&&button.getWidth()>0,"Toolbar missing");
        event(button,MotionEvent.ACTION_DOWN,.5f);
      }
      if(StudioMotion.enabled(clock))require(allAlpha(1f),"Toolbar alpha jumped on press");
    });
    await(()->allAlpha(.56f),"Toolbar did not dim");
    main(()->{
      for(View button:buttons)event(button,MotionEvent.ACTION_CANCEL,.5f);
      if(StudioMotion.enabled(clock))require(allAlpha(.56f),"Release snapped");
    });
    await(()->allAlpha(1),"Cancellation left toolbar dim");
    main(()->{
      require(clicks==0,"Cancelled action fired");
      event(buttons[0],MotionEvent.ACTION_DOWN,.5f);
      event(buttons[0],MotionEvent.ACTION_UP,.5f);
      if(StudioMotion.enabled(clock))require(buttons[0].getAlpha()<1,"Quick tap was invisible");
      float before=buttons[0].getAlpha();
      event(buttons[0],MotionEvent.ACTION_DOWN,.5f);
      if(StudioMotion.enabled(clock))require(buttons[0].getAlpha()==before,"Retarget jumped");
    });
    await(()->clicks==1&&buttons[0].getAlpha()<.58f,"Interrupted return failed");
    main(()->event(buttons[0],MotionEvent.ACTION_MOVE,-2));
    await(()->buttons[0].getAlpha()==1,"Drag out kept button pressed");
    main(()->{
      event(buttons[0],MotionEvent.ACTION_CANCEL,.5f);
      appearance.edit().putBoolean("reduce_motion",true).apply();
      for(View button:buttons)event(button,MotionEvent.ACTION_DOWN,.5f);
      require(allAlpha(.56f),"Reduced motion lost touch feedback");
      for(View button:buttons)event(button,MotionEvent.ACTION_CANCEL,.5f);
      require(allAlpha(1f)&&clicks==1,"Reduced motion cancellation");
      swipe(clock.tabs,.62f,.12f,false);swipe(photos,.76f,.24f,false);
      require(clock.current==0&&clock.tabs.pos==0&&!clock.tabs.spring.running,"Reduced Clock movement");
      require(photos.selected==0&&photos.pillX==0&&!photos.pill.running,"Reduced Photos movement");
      event(buttons[0],MotionEvent.ACTION_DOWN,.5f);
      strip.removeView(buttons[0]);
      require(buttons[0].getAlpha()==1f,"Detached button remained dim");
      event(photos,MotionEvent.ACTION_DOWN,.24f);
      clock.overlay.removeView(photos);
      require(!photos.tracking&&!photos.lifted&&photos.pressK==0,"Detached bar still tracking");
    });
  }

  @Override public void onStart(){
    Bundle out=new Bundle();
    SharedPreferences savedClock=null;boolean hadMotion=false,previous=false,hadTab=false;int oldTab=0;
    try{
      require("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE),"Disposable emulator required");
      Context context=getTargetContext();
      appearance=context.getSharedPreferences("appearance",0);
      hadMotion=appearance.contains("reduce_motion");previous=appearance.getBoolean("reduce_motion",false);
      savedClock=ClockStore.prefs(context);hadTab=savedClock.contains("tab");oldTab=savedClock.getInt("tab",0);
      appearance.edit().putBoolean("reduce_motion",false).commit();
      context.startActivity(new Intent(context,ClockActivity.class).putExtra(ClockActivity.EXTRA_TAB,0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      await(()->clock!=null&&clock.hasWindowFocus()&&clock.tabs.getWidth()>0,"Clock launch failed");
      main(this::mount);
      await(()->photos.getWidth()>0&&buttons[0].getWidth()>0,"Layout did not complete");
      checkTabs();checkButtons();out.putString("result","passed");
    }catch(Throwable t){out.putString("error",android.util.Log.getStackTraceString(t));}
    finally{
      if(clock!=null)main(clock::finish);
      if(appearance!=null){SharedPreferences.Editor e=appearance.edit();if(hadMotion)e.putBoolean("reduce_motion",previous);else e.remove("reduce_motion");e.commit();}
      if(savedClock!=null){SharedPreferences.Editor e=savedClock.edit();if(hadTab)e.putInt("tab",oldTab);else e.remove("tab");e.commit();}
    }
    out.putInt("checks",checks);finish(out.containsKey("error")?0:-1,out);
  }
}
