package dev.glint.launcher;
import android.app.*;
import android.content.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.*;
import android.view.*;
import java.lang.reflect.*;
import java.util.concurrent.atomic.AtomicReference;
/** Release checks for a disposable emulator: public defaults, real shader draw and touch cleanup. */
public final class GlassReleaseCheck extends Instrumentation {
 int checks; volatile HomeActivity home;
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void callActivityOnResume(Activity a){super.callActivityOnResume(a);if(a instanceof HomeActivity)home=(HomeActivity)a;}
 void require(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 void main(Runnable r){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{r.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new RuntimeException(error.get());}
 Object field(Object o,String name){try{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}catch(Exception e){throw new RuntimeException(e);}}
 LiquidTouch drop;
 void capture(String name)throws Exception{Bitmap image=getUiAutomation().takeScreenshot();require(image!=null,"Screenshot unavailable");try(java.io.FileOutputStream stream=new java.io.FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir(null),name))){image.compress(Bitmap.CompressFormat.PNG,100,stream);}image.recycle();}
 public void onStart(){Bundle result=new Bundle();try{
  require("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE),"Disposable emulator required");
  require(!Edition.PERSONAL,"Personal edition in public kit");
  require(getTargetContext().getPackageName().equals("dev.glint.launcher"),"Wrong package");
  require(GlintUpdater.feed(getTargetContext()).equals(GlintUpdater.PUBLIC_FEED),"Wrong update channel");
  getTargetContext().getSharedPreferences("studio",0).edit().putBoolean("welcomed",true).putBoolean("system_wallpaper",false).commit();
  getTargetContext().getSharedPreferences("appearance",0).edit().putBoolean("reduce_motion",false).commit();
  getTargetContext().startActivity(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  for(int i=0;i<80&&(home==null||!home.hasWindowFocus());i++)Thread.sleep(100);
  require(home!=null&&home.hasWindowFocus(),"Home did not launch");Thread.sleep(1000);
  main(()->{
   require(LiquidTouch.supported()==(Build.VERSION.SDK_INT>=33),"Wrong touch API guard");
   View v=new View(home);v.layout(0,0,400,200);
   LiquidGlass.Surface glass=LiquidGlass.apply(v,24,LiquidGlass.Style.CLEAR,0x18FFFFFF);glass.setBounds(0,0,400,200);
   RenderNode node=new RenderNode("release-glass-check");node.setPosition(0,0,400,200);RecordingCanvas c=node.beginRecording();try{glass.draw(c);}finally{node.endRecording();}
   if(Build.VERSION.SDK_INT>=33){
    require(LiquidGlass.available(),"Glass silently fell back");require(glass.paint.getShader()!=null,"Glass did not bind a shader");
    new RuntimeShader(LiquidTouch.AGSL);checks++;
    require(LiquidGlass.reshades>0,"No glass surfaces shaded");
    v.setScaleX(.8f);v.setScaleY(.7f);float[] scale=glass.screenScale();require(Math.abs(scale[0]-.8f)<.001f&&Math.abs(scale[1]-.7f)<.001f,"Scaled glass samples wrong transform");
    drop=new LiquidTouch(home.root,new LiquidTouch.Host(){public boolean allowed(){return true;}public View dock(){return null;}public View pill(){return null;}});
    long now=SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,350,600,0);drop.touch(e);e.recycle();
   }else require(!LiquidGlass.available(),"Android 12 did not use fallback");
  });
  if(Build.VERSION.SDK_INT>=33){Thread.sleep(350);main(()->{require(Boolean.FALSE.equals(field(drop,"failed")),"Touch shader failed");require(Boolean.TRUE.equals(field(drop,"applied")),"Drop never reached render effect");drop.cancel();require(Boolean.FALSE.equals(field(drop,"applied"))&&Boolean.FALSE.equals(field(drop,"looping")),"Drop kept rendering after cancel");});}
  if(Build.VERSION.SDK_INT>=33){
   Bitmap art=Bitmap.createBitmap(540,1170,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(art);Paint paint=new Paint();
   paint.setShader(new LinearGradient(0,0,540,1170,new int[]{0xFF0B1541,0xFF286B9B,0xFFB66B80,0xFF291C46},null,Shader.TileMode.CLAMP));canvas.drawRect(0,0,540,1170,paint);paint.setShader(null);paint.setColor(0xFFDBA58E);canvas.drawCircle(380,430,160,paint);paint.setColor(0xFF27496D);canvas.drawCircle(120,850,260,paint);
   java.io.File photo=new java.io.File(getTargetContext().getCacheDir(),"release-test-wallpaper.png");try(java.io.FileOutputStream stream=new java.io.FileOutputStream(photo)){art.compress(Bitmap.CompressFormat.PNG,100,stream);}art.recycle();
   AtomicReference<Boolean> chosen=new AtomicReference<>();main(()->GlassWallpaper.choose(home,android.net.Uri.fromFile(photo),ok->{if(ok)home.syncBackdrop();chosen.set(ok);}));
   for(int i=0;i<120&&chosen.get()==null;i++)Thread.sleep(100);
   require(Boolean.TRUE.equals(chosen.get()),"Wallpaper selection failed");
   main(()->{require(GlassWallpaper.ready(),"Chosen wallpaper unavailable to glass");require(home.prefs.getInt(GlassWallpaper.ID,-1)==android.app.WallpaperManager.getInstance(home).getWallpaperId(android.app.WallpaperManager.FLAG_SYSTEM),"Saved crop belongs to a different wallpaper");require(LiquidGlass.available(),"Photo glass fell back");});
   Thread.sleep(1200);capture("glass-release-home.png");main(()->home.openLibrary(false));Thread.sleep(1200);capture("glass-release-library.png");main(()->home.closeAll(false));
   photo.delete();
  }
  result.putString("result","passed");result.putInt("checks",checks);result.putInt("api",Build.VERSION.SDK_INT);
 }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}finally{if(drop!=null)main(()->drop.cancel());}
 finish(result.containsKey("error")?0:-1,result);}
}
