package dev.glint.launcher;
import android.app.*;
import android.content.*;
import android.content.SharedPreferences;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicReference;
/** Exercises cold/warm launches and returns only on a disposable emulator. */
public final class LaunchMotionCheck extends Instrumentation {
 volatile HomeActivity home;volatile Activity opened;volatile long pausedAt;volatile boolean expectReturn;volatile String returnError;int checks,launches;
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void callActivityOnResume(Activity a){super.callActivityOnResume(a);if(a instanceof HomeActivity){home=(HomeActivity)a;if(expectReturn){expectReturn=false;try{checkReturnFrame();}catch(Throwable t){returnError=t.toString();}}}else opened=a;}
 void checkReturnFrame(){
  require(Math.abs(home.launchFocus-1)<.001f,"Home is still leaning toward the app on its first return frame");
  require(home.launchSpring==null||!home.launchSpring.running,"Return started another focus animation");
  // iPhone's landing: Home may start small, blurred and dimmed, but only as the one landing, already under way.
  require(home.landFocus>=1-1e-3f||(home.landSpring!=null&&home.landSpring.running),"Home is held small or blurred without landing");
  require(!home.badgesGated,"Badges are waiting for a delayed return fade");
 }
 /** Within half a second of coming back, Home has landed: full size, sharp, undimmed, nothing over it. */
 void checkLanded()throws Exception{
  for(int i=0;i<16;i++){boolean[] busy={false};main(()->busy[0]=home.landSpring!=null&&home.landSpring.running);if(!busy[0])break;Thread.sleep(50);}
  main(()->{
   require(Math.abs(home.landFocus-1)<.001f,"Home never finished landing");
   require(Math.abs(home.stage.getAlpha()-1)<.001f,"Home is transparent after landing");
   require(home.mirror.getVisibility()!=View.VISIBLE,"Blurred Home copy is still covering Home after landing");
   require(Math.abs(home.stage.getScaleX()-1)<.001f,"Home did not land at full size");
   require(home.landScrim.getVisibility()!=View.VISIBLE,"Home is still dimmed after landing");
  });
 }
 public void callActivityOnPause(Activity a){if(a instanceof HomeActivity)pausedAt=SystemClock.uptimeMillis();super.callActivityOnPause(a);}
 void require(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 void main(Runnable run){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{run.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new RuntimeException(error.get());}
 void home()throws Exception{getTargetContext().startActivity(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));for(int i=0;i<70;i++){if(home!=null&&home.resumed&&home.hasWindowFocus()){boolean[] settled={false};main(()->settled[0]=Math.abs(home.launchFocus-1)<.01f);if(settled[0]){Thread.sleep(100);return;}}Thread.sleep(100);}throw new AssertionError("Home did not regain focus");}
 void launch(String pkg,float x,float y)throws Exception{
  home();ImageView[] icon={null};opened=null;pausedAt=0;returnError=null;long[] dispatched={0};
  main(()->{home.closeAll(false);home.setEditing(false);home.resetLaunch();home.settleLanding();int size=Glint.dp(home,60);ImageView image=new ImageView(home);image.setImageBitmap(home.icon("com.android.settings",size));home.root.addView(image,new FrameLayout.LayoutParams(size,size));image.setX(home.root.getWidth()*x);image.setY(home.root.getHeight()*y);icon[0]=image;});Thread.sleep(80);
  try{
   main(()->{dispatched[0]=SystemClock.uptimeMillis();home.launch(pkg,icon[0]);require(home.pendingApp==null,"App is waiting for a separate placeholder animation");require(home.launchCard.getVisibility()!=View.VISIBLE,"A placeholder precedes the real app window");require(icon[0].getAlpha()==1,"Source icon was stranded invisible");require(home.stage.getAlpha()==1,"Home fades underneath the opening window");require(home.mirror.getVisibility()!=View.VISIBLE,"Launch hides Home behind blur");});
   for(int i=0;i<70&&home.resumed;i++)Thread.sleep(50);
   require(!home.resumed&&pausedAt>0,"Target never took over from Home");expectReturn=true;
   if(pkg.startsWith("@")){for(int i=0;i<70&&opened==null;i++)Thread.sleep(50);require(opened!=null,"Glint screen never resumed");require(opened.getIntent().getBooleanExtra("dev.glint.launcher.HOME_LAUNCH",false),"Glint screen can override the icon-origin entrance");main(()->opened.finish());}
   Bundle status=new Bundle();status.putString("launch",pkg+" pause_ms="+(pausedAt-dispatched[0]));sendStatus(1,status);launches++;
  }finally{home();require(returnError==null,"First return frame: "+returnError);checkLanded();main(()->{checkReturnFrame();home.root.removeView(icon[0]);require(home.pendingApp==null&&!home.launched,"Return left a deferred launch");require(Math.abs(home.launchFocus-1)<.01f,"Home did not settle on return");});}
 }
 android.view.animation.Transformation sample(android.view.animation.Animation a,long time){a.reset();a.initialize(1080,2340,1080,2340);a.setStartTime(0);android.view.animation.Transformation out=new android.view.animation.Transformation();a.getTransformation(time,out);return out;}
 float scale(android.view.animation.Transformation t){float[] m=new float[9];t.getMatrix().getValues(m);return m[android.graphics.Matrix.MSCALE_X];}
 public void onStart(){Bundle out=new Bundle();SharedPreferences appearance=null;boolean hadReduce=false,reduce=false,hadStyle=false;String style=null;
  try{
   if(!"ranchu".equals(Build.HARDWARE)&&!"goldfish".equals(Build.HARDWARE)&&!Build.MODEL.contains("sdk"))throw new IllegalStateException("Disposable emulator required");
   home();appearance=home.getSharedPreferences("appearance",0);hadReduce=appearance.contains("reduce_motion");reduce=appearance.getBoolean("reduce_motion",false);hadStyle=appearance.contains("launch_style");style=appearance.getString("launch_style","scale");appearance.edit().putBoolean("reduce_motion",false).putString("launch_style","scale").commit();
   for(float[] point:new float[][]{{.04f,.3f},{.44f,.3f},{.84f,.3f},{.04f,.82f},{.84f,.82f}})launch("com.android.settings",point[0],point[1]);
   launch("@calculator",.44f,.3f);launch("@calculator",.84f,.82f);launch("@clock",.04f,.82f);
   appearance.edit().putString("launch_style","clip").commit();launch("@calculator",.44f,.3f);
   appearance.edit().putString("launch_style","none").commit();launch("@calculator",.44f,.3f);
   appearance.edit().putString("launch_style","scale").putBoolean("reduce_motion",true).commit();launch("com.android.settings",.44f,.3f);launch("@calculator",.44f,.3f);
   main(()->{
    home.closeAll(false);home.openLibrary(false);home.library.progress.snapQuiet(1);
    home.onNewIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT));
    require(home.open.isEmpty(),"Returning with Home waits for the Library to fade out");checkReturnFrame();
    android.view.animation.Animation close=android.view.animation.AnimationUtils.loadAnimation(home,R.anim.app_return);
    close.initialize(home.root.getWidth(),home.root.getHeight(),home.root.getWidth(),home.root.getHeight());close.setStartTime(0);
    for(long time:new long[]{0,90,180,270,360}){android.view.animation.Transformation frame=new android.view.animation.Transformation();close.getTransformation(time,frame);require(frame.getAlpha()==1,"The closing screen fades Home underneath it");}
   });
   main(()->{
    android.view.animation.Animation entering=android.view.animation.AnimationUtils.loadAnimation(home,R.anim.app_open),departing=android.view.animation.AnimationUtils.loadAnimation(home,R.anim.app_close);
    entering.initialize(1080,2340,1080,2340);departing.initialize(1080,2340,1080,2340);
    require(entering.computeDurationHint()>=400,"Opening motion is too brief to see");require(departing.computeDurationHint()>=340,"Closing motion is too brief to see");
    android.view.animation.Transformation start=sample(entering,0),middle=sample(entering,100),end=sample(entering,420);
    require(scale(start)<.8f&&start.getAlpha()==1,"Opening is only a faint fade");
    // From an icon: a small opaque card that grows out of it (iPhone's ~0.2 s; the long travel keeps it visible).
    android.view.animation.Animation fromIcon=android.view.animation.AnimationUtils.loadAnimation(home,home.getResources().getIdentifier("app_open_c3_r5","anim",home.getPackageName()));
    fromIcon.initialize(1080,2340,1080,2340);require(fromIcon.computeDurationHint()>=280,"Opening from an icon is too brief to see");
    android.view.animation.Transformation iconStart=sample(fromIcon,0),iconMiddle=sample(fromIcon,90),iconEnd=sample(fromIcon,300);
    require(scale(iconStart)<.25f&&iconStart.getAlpha()==1,"Opening doesn't start at the icon");require(scale(iconMiddle)>scale(iconStart)&&scale(iconMiddle)<.99f,"Opening from an icon jumps");require(Math.abs(scale(iconEnd)-1)<.001f,"Opening from an icon never settles");require(scale(middle)>scale(start)&&scale(middle)<.99f,"Opening jumps straight to full screen");require(Math.abs(scale(end)-1)<.001f,"Opening never settles");
    middle=sample(departing,180);require(scale(middle)<.95f&&middle.getAlpha()==1,"Closing fades before visible movement");require(sample(departing,360).getAlpha()<.01f,"Outgoing window did not clear");
   });
   out.putString("result","passed");out.putInt("checks",checks);out.putInt("launches",launches);
  }catch(Throwable t){out.putString("error",android.util.Log.getStackTraceString(t));}
  finally{if(appearance!=null){SharedPreferences.Editor edit=appearance.edit();if(hadReduce)edit.putBoolean("reduce_motion",reduce);else edit.remove("reduce_motion");if(hadStyle)edit.putString("launch_style",style);else edit.remove("launch_style");edit.commit();}}
  finish(out.containsKey("error")?0:-1,out);
 }
}
