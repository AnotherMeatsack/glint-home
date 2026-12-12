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
 void checkWeather()throws Exception{
  // Local midnight in UTC+9 on November 2. The UTC date is still November 1.
  long now=java.time.Instant.parse("2026-11-01T15:00:00Z").toEpochMilli();
  org.json.JSONObject forecast=new org.json.JSONObject("{'utc_offset_seconds':32400,"
   +"'current':{'temperature_2m':68,'weather_code':2,'is_day':0},"
   +"'daily':{'time':['2026-11-01','2026-11-02','2026-11-03'],'temperature_2m_max':[81,77,90],'temperature_2m_min':[45,50,65]},"
   +"'hourly':{'time':['2026-11-01T23:00','2026-11-02T00:00','2026-11-02T01:00'],"
   +"'temperature_2m':[63,65,59],'weather_code':[3,61,0],'is_day':[0,0,0],'precipitation_probability':[85,35,20]}}");
  WeatherFeed.Now current=WeatherFeed.parse(forecast,"Test",now,now);
  require(current.high==77&&current.low==50,"Wrong date for forecast high and low");
  require(current.hours.size()==2&&current.hours.get(0)[0]==now,"Previous hour leaked into Now");
  forecast.put("daily",new org.json.JSONObject("{'time':['2026-11-02','2026-11-03'],'temperature_2m_max':[77,90],'temperature_2m_min':[50,65]}"));
  forecast.getJSONObject("hourly").getJSONArray("temperature_2m").put(1,org.json.JSONObject.NULL);
  WeatherFeed.Now fallback=WeatherFeed.parse(forecast,"Test",now,now);
  require(fallback.high==77&&fallback.low==50,"Forecast starting today skipped first day");
  require(fallback.hours.size()==2&&fallback.hours.get(0)[3]==-1&&fallback.hours.get(1)[3]==20,"Future precipitation shown as current");
  main(()->{
   SharedPreferences prefs=home.getSharedPreferences(WeatherData.PREFS,0);
   String previous=prefs.getString("unit",null);
   try{
    WeatherData.setFahrenheit(home,true);
    TodayView.WeatherFace face=home.stackWeather;
    face.bind(current);
    require("68°".equals(face.tempText)&&face.tempText.equals(face.hourTemp[0])&&face.hourCode[0]==2,"Now disagrees with current conditions");
    require("35%".equals(face.chance[0])&&!face.hourDay[1],"Wrong precipitation or night state");
    WeatherData.setFahrenheit(home,false);
    require("20°".equals(face.tempText)&&"15°".equals(face.hourTemp[1])&&"H:25°  L:10°".equals(face.hlText),"Unit change did not update current and forecast temperatures");
    require(((View)face.getParent()).getContentDescription().toString().contains("20 degrees Celsius"),"Stale spoken temperature");
   }finally{prefs.edit().putString("unit",previous).apply();}
  });
 }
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
   checkWeather();
   main(()->{
    WeatherFeed.Now w=new WeatherFeed.Now();
    w.place="Monterey";w.condition="Partly Cloudy";w.code=2;w.cloud=.42f;w.temp=64;w.high=69;w.low=54;w.day=true;
    java.util.Calendar clock=java.util.Calendar.getInstance();
    clock.set(2026,10,2,15,0);
    int[] codes={2,2,61,63,61,0},chance={10,30,65,85,50,5};
    for(int i=0;i<6;i++)w.hours.add(new long[]{clock.getTimeInMillis()+i*3600000L,640-17*i,codes[i],chance[i],i<2?1:0});
    home.stack.go(home.stackPages.indexOf("weather"),false);
    TodayView.WeatherFace face=home.stackWeather;
    face.bind(w);
    require(face.hourDay[0]&&!face.hourDay[5],"Sun shown after sunset");
    require(face.chance[0]==null&&"30%".equals(face.chance[1]),"Chance threshold");
    require(face.hours==6&&face.visiblePlace.equals(w.place),"Forecast layout");
    require(LiquidGlass.available(),"Weather glass fell back");
   });
   Thread.sleep(1500);capture("weather.png");
   main(()->{
    LiquidGlass.Surface s=home.stackWeather.glass;
    s.setHotspot(home.stackWeather.getWidth()*.24f,home.stackWeather.getHeight()*.26f);
    require(s.setState(new int[]{android.R.attr.state_pressed}),"Press ignored");
    require(!s.setState(new int[]{android.R.attr.state_pressed,android.R.attr.state_focused}),"Focus restarted press");
    s.jumpToCurrentState();
    require(s.press==1f,"Press did not finish");
   });
   Thread.sleep(900);capture("press.png");
   main(()->{
    TodayView.WeatherFace face=home.stackWeather;
    face.glass.setState(new int[0]);
    face.glass.setState(new int[]{android.R.attr.state_pressed});
    face.glass.setState(new int[0]);
    face.glass.jumpToCurrentState();
    require(face.glass.press==0,"Interrupted release left a highlight");
    WeatherFeed.Now legacy=new WeatherFeed.Now();
    legacy.code=0;legacy.place="A very long location name that cannot fit on a normal widget";
    legacy.hours.add(new long[]{0,600,0,0});
    face.bind(legacy);
    require(face.hours==1&&face.chance[0]==null,"Legacy forecast");
    require(face.visiblePlace.endsWith("…"),"Place name overlaps icon");
    face.bind(null);
    require(face.hours==0&&face.visiblePlace.equals("Weather"),"Missing forecast");
   });
   photo.delete();
  }
  result.putString("result","passed");result.putInt("checks",checks);result.putInt("api",Build.VERSION.SDK_INT);
 }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}finally{if(drop!=null)main(()->drop.cancel());}
 finish(result.containsKey("error")?0:-1,result);}
}
