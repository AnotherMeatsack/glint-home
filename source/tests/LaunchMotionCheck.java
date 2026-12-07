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
  require(Math.abs(home.launchFocus-1)<.001f,"Home is still dimmed on its first return frame");
  require(home.launchSpring==null||!home.launchSpring.running,"Return started another focus animation");
  require(Math.abs(home.stage.getAlpha()-1)<.001f,"Home is transparent on return");
  require(home.mirror.getVisibility()!=View.VISIBLE,"Blurred Home copy is still covering the return");
  require(Math.abs(home.stage.getScaleX()-1)<.001f,"Home starts another zoom after return");
  require(!home.badgesGated,"Badges are waiting for a delayed return fade");
 }
 public void callActivityOnPause(Activity a){if(a instanceof HomeActivity)pausedAt=SystemClock.uptimeMillis();super.callActivityOnPause(a);}
 void require(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 void main(Runnable run){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{run.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new RuntimeException(error.get());}
 void home()throws Exception{getTargetContext().startActivity(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));for(int i=0;i<70;i++){if(home!=null&&home.resumed&&home.hasWindowFocus()){boolean[] settled={false};main(()->settled[0]=Math.abs(home.launchFocus-1)<.01f);if(settled[0]){Thread.sleep(100);return;}}Thread.sleep(100);}throw new AssertionError("Home did not regain focus");}
 void launch(String pkg,float x,float y)throws Exception{
  home();ImageView[] icon={null};opened=null;pausedAt=0;returnError=null;long[] dispatched={0};
  main(()->{home.closeAll(false);home.setEditing(false);home.resetLaunch();int size=Glint.dp(home,60);ImageView image=new ImageView(home);image.setImageBitmap(home.icon("com.android.settings",size));home.root.addView(image,new FrameLayout.LayoutParams(size,size));image.setX(home.root.getWidth()*x);image.setY(home.root.getHeight()*y);icon[0]=image;});Thread.sleep(80);
  try{
   main(()->{dispatched[0]=SystemClock.uptimeMillis();home.launch(pkg,icon[0]);require(home.pendingApp==null,"App is waiting for a separate placeholder animation");require(home.launchCard.getVisibility()!=View.VISIBLE,"A placeholder precedes the real app window");require(icon[0].getAlpha()==1,"Source icon was stranded invisible");});
   for(int i=0;i<70&&home.resumed;i++)Thread.sleep(50);
   require(!home.resumed&&pausedAt>0,"Target never took over from Home");expectReturn=true;
   if(pkg.startsWith("@")){for(int i=0;i<70&&opened==null;i++)Thread.sleep(50);require(opened!=null,"Glint screen never resumed");require(opened.getIntent().getBooleanExtra("dev.glint.launcher.HOME_LAUNCH",false),"Glint screen can override the icon-origin entrance");main(()->opened.finish());}
   Bundle status=new Bundle();status.putString("launch",pkg+" pause_ms="+(pausedAt-dispatched[0]));sendStatus(1,status);launches++;
  }finally{home();require(returnError==null,"First return frame: "+returnError);main(()->{checkReturnFrame();home.root.removeView(icon[0]);require(home.pendingApp==null&&!home.launched,"Return left a deferred launch");require(Math.abs(home.launchFocus-1)<.01f,"Home did not settle on return");});}
 }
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
    for(long time:new long[]{0,60,120,180}){android.view.animation.Transformation frame=new android.view.animation.Transformation();close.getTransformation(time,frame);require(frame.getAlpha()==1,"The closing screen fades Home underneath it");}
   });
   out.putString("result","passed");out.putInt("checks",checks);out.putInt("launches",launches);
  }catch(Throwable t){out.putString("error",android.util.Log.getStackTraceString(t));}
  finally{if(appearance!=null){SharedPreferences.Editor edit=appearance.edit();if(hadReduce)edit.putBoolean("reduce_motion",reduce);else edit.remove("reduce_motion");if(hadStyle)edit.putString("launch_style",style);else edit.remove("launch_style");edit.commit();}}
  finish(out.containsKey("error")?0:-1,out);
 }
}
