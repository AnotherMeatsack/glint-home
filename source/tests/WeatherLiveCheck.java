package dev.glint.launcher;
import android.app.Instrumentation;
import android.os.Bundle;
import java.util.*;
import java.util.concurrent.*;
/** Live city lookup and forecast checks, including search while forecast workers are busy. */
public final class WeatherLiveCheck extends Instrumentation {
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void onStart(){Bundle result=new Bundle();CountDownLatch release=new CountDownLatch(1);try{
  CountDownLatch occupied=new CountDownLatch(3);for(int i=0;i<3;i++)WeatherData.IO.execute(()->{occupied.countDown();try{release.await(12,TimeUnit.SECONDS);}catch(InterruptedException ignored){}});if(!occupied.await(3,TimeUnit.SECONDS))throw new AssertionError("Forecast workers did not start");
  for(String name:new String[]{"Oxnard","Los Angeles"}){
   CountDownLatch found=new CountDownLatch(1);ArrayList<WeatherData.Place> places=new ArrayList<>();long began=android.os.SystemClock.uptimeMillis();WeatherData.search(name,list->{places.addAll(list);found.countDown();});if(!found.await(10,TimeUnit.SECONDS)||places.isEmpty())throw new AssertionError("City lookup failed: "+name);result.putLong(name+" search_ms",android.os.SystemClock.uptimeMillis()-began);release.countDown();
   WeatherData.Place city=null;for(WeatherData.Place place:places)if(place.name.equalsIgnoreCase(name)&&place.region.contains("California")){city=place;break;}if(city==null)throw new AssertionError("California match missing: "+name);
   CountDownLatch loaded=new CountDownLatch(1);WeatherData.Forecast[] forecast={null};began=android.os.SystemClock.uptimeMillis();WeatherData.load(getTargetContext(),city,true,value->{forecast[0]=value;loaded.countDown();});if(!loaded.await(25,TimeUnit.SECONDS)||forecast[0]==null||!forecast[0].valid())throw new AssertionError("Forecast failed: "+name);WeatherData.Forecast f=forecast[0];if(f.temp<-80||f.temp>65||f.days<2||f.n<12)throw new AssertionError("Invalid forecast values: "+name);result.putLong(name+" forecast_ms",android.os.SystemClock.uptimeMillis()-began);result.putString(name+" provider",f.limited?"NWS":"Open-Meteo");result.putInt(name+" hours",f.n);
  }
  result.putString("result","passed");
 }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}finally{release.countDown();}finish(result.containsKey("error")?0:-1,result);}
}
