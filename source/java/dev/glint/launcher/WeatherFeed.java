package dev.glint.launcher;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

/**
 * Local weather for the Daylight light and the Weather widget, from Open-Meteo (free, no account, no key).
 * Only a coarse position leaves the phone: the last known location rounded to 0.1° (about 10 km), or, without
 * location access, the time zone's reference city. Results are cached for 30 minutes; nothing else is sent.
 */
final class WeatherFeed {
  private WeatherFeed(){}
  static final String PREFS="weather";
  static final long FRESH=30*60_000L;

  /** What the light and widgets need, already reduced to 0…1 intensities. */
  static final class Now {
    String place="",condition="";int code=-1;boolean day=true;
    float temp,high,low,cloud,rain,snow,fog,storm,wind;long at;
    final ArrayList<long[]> hours=new ArrayList<>();          // {epochMillis, temp×10, code, precipitationChance, daylight (1/0 or -1 if unavailable)}
    boolean valid(){return code>=0;}
  }

  static volatile Now current;static volatile boolean fetching;
  interface Listener{void weather(Now n);}
  static final ArrayList<Listener> listeners=new ArrayList<>();
  static void listen(Listener l){synchronized(listeners){listeners.add(l);}}
  static void unlisten(Listener l){synchronized(listeners){listeners.remove(l);}}

  /** The cached weather (or a preview override), parsed once. */
  static Now get(Context c){
    Now n=current;if(n!=null)return n;
    SharedPreferences p=c.getSharedPreferences(PREFS,0);String raw=p.getString("json",null);
    if(raw!=null)try{n=parse(new JSONObject(raw),p.getString("place",""),p.getLong("at",0));}catch(Exception ignored){}
    if(n==null)n=new Now();
    applyPreview(c,n);
    current=n;DaylightRenderer.weather(n);return n;
  }

  /** Refreshes in the background when the cache is older than 30 minutes (or when forced). */
  static void refresh(Context c,boolean force){
    Context app=c.getApplicationContext();
    SharedPreferences prefs=app.getSharedPreferences(PREFS,0);long at=prefs.getLong("at",0);
    // A reading taken from the time zone's city is replaced as soon as the phone's own (coarse) position is available.
    boolean better=prefs.getBoolean("approx",!prefs.contains("approx")||prefs.contains("json")&&!prefs.contains("approx"))&&app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    if(!force&&!better&&System.currentTimeMillis()-at<FRESH)return;
    if(fetching)return;fetching=true;
    new Thread(()->{
      try{
        double[] pos=position(app);
        android.util.Log.i("GlintWeather","fetching ("+(pos[2]==0?"time zone city":"coarse location")+")");
        JSONObject j=new JSONObject(WeatherData.fetchForecast(pos[0],pos[1]));
        JSONObject cur=j.optJSONObject("current");if(cur!=null){cur.put("temperature_2m",cur.optDouble("temperature_2m")*9/5+32);cur.put("wind_speed_10m",cur.optDouble("wind_speed_10m")/1.609344);}
        JSONObject hourly=j.optJSONObject("hourly"),daily=j.optJSONObject("daily");
        if(hourly!=null)fahrenheit(hourly.optJSONArray("temperature_2m"));
        if(daily!=null){fahrenheit(daily.optJSONArray("temperature_2m_max"));fahrenheit(daily.optJSONArray("temperature_2m_min"));}
        String place=placeName(app,pos);
        long now=System.currentTimeMillis();
        app.getSharedPreferences(PREFS,0).edit().putString("json",j.toString()).putString("place",place).putLong("at",now).putBoolean("approx",pos[2]==0).apply();
        Now n=parse(j,place,now);applyPreview(app,n);current=n;notifyAll(n);
      }catch(Exception e){android.util.Log.i("GlintWeather","refresh failed: "+e);}
      finally{fetching=false;}
    },"Glint weather").start();
  }

  static void fahrenheit(JSONArray values)throws JSONException{if(values!=null)for(int i=0;i<values.length();i++)if(!values.isNull(i))values.put(i,values.getDouble(i)*9/5+32);}

  static void notifyAll(Now n){
    DaylightRenderer.weather(n);
    ArrayList<Listener> copy;synchronized(listeners){copy=new ArrayList<>(listeners);}
    android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    for(Listener l:copy)main.post(()->l.weather(n));
  }

  /** Last known coarse location rounded to 0.1°, or the time zone's reference city. */
  static double[] position(Context c){
    if(c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED)try{
      LocationManager lm=c.getSystemService(LocationManager.class);Location best=null;
      for(String p:new String[]{LocationManager.FUSED_PROVIDER,LocationManager.NETWORK_PROVIDER,LocationManager.PASSIVE_PROVIDER,LocationManager.GPS_PROVIDER}){
        try{Location l=lm.getLastKnownLocation(p);if(l!=null&&(best==null||l.getTime()>best.getTime()))best=l;}catch(Exception ignored){}
      }
      if(best!=null)return new double[]{Math.round(best.getLatitude()*10)/10.0,Math.round(best.getLongitude()*10)/10.0,1};
    }catch(Exception ignored){}
    SunLight.Place p=SunLight.place(TimeZone.getDefault());
    return new double[]{p.lat,p.lon,0};
  }
  static String placeName(Context c,double[] pos){
    if(pos[2]==0)return SunLight.place(TimeZone.getDefault()).name;
    try{
      List<Address> a=new Geocoder(c,Locale.US).getFromLocation(pos[0],pos[1],1);
      if(a!=null&&!a.isEmpty()){String l=a.get(0).getLocality();if(l==null)l=a.get(0).getSubAdminArea();if(l!=null)return l;}
    }catch(Exception ignored){}
    return "";
  }

  /** The shared launcher cache stores Fahrenheit, independent of the Weather app's display unit. */
  static int degrees(float value,boolean fahrenheit){
    return Math.round(fahrenheit?value:(value-32f)*5f/9f);
  }

  static Now parse(JSONObject j,String place,long at){
    return parse(j,place,at,System.currentTimeMillis());
  }
  static Now parse(JSONObject j,String place,long at,long now){
    Now n=new Now();n.place=place==null?"":place;n.at=at;
    JSONObject cur=j.optJSONObject("current");if(cur==null)return n;
    n.code=cur.optInt("weather_code",-1);n.temp=(float)cur.optDouble("temperature_2m",0);n.day=cur.optInt("is_day",1)==1;
    n.cloud=(float)cur.optDouble("cloud_cover",0)/100f;n.wind=(float)cur.optDouble("wind_speed_10m",0);
    float precip=(float)cur.optDouble("precipitation",0);
    int offset=j.optInt("utc_offset_seconds",0);
    JSONObject daily=j.optJSONObject("daily");
    if(daily!=null){
      // Open-Meteo includes yesterday, while the NWS fallback starts today. Match the forecast's civil date.
      JSONArray dates=daily.optJSONArray("time"),hi=daily.optJSONArray("temperature_2m_max"),lo=daily.optJSONArray("temperature_2m_min");
      int index=0;
      for(int i=0;dates!=null&&i<dates.length();i++){
        long midnight=WeatherData.local(dates.optString(i),offset);
        if(midnight>now)break;
        if(midnight>0)index=i;
      }
      if(hi!=null)n.high=(float)hi.optDouble(index,n.temp);
      if(lo!=null)n.low=(float)lo.optDouble(index,n.temp);
    }
    JSONObject hourly=j.optJSONObject("hourly");
    if(hourly!=null){
      JSONArray t=hourly.optJSONArray("time"),tt=hourly.optJSONArray("temperature_2m"),cc=hourly.optJSONArray("weather_code"),pp=hourly.optJSONArray("precipitation_probability"),sun=hourly.optJSONArray("is_day");
      for(int i=0;t!=null&&tt!=null&&cc!=null&&i<t.length()&&n.hours.size()<12;i++){
        long ms=WeatherData.local(t.optString(i),offset);
        if(ms+WeatherData.HOUR<=now||tt.isNull(i)||cc.isNull(i))continue;
        // Keep a future hour (and its precipitation probability) out of the Now slot if this hour is missing.
        if(n.hours.isEmpty()&&ms>now)n.hours.add(new long[]{now,Math.round(n.temp*10),n.code,-1,n.day?1:0});
        n.hours.add(new long[]{ms,Math.round(tt.optDouble(i)*10),cc.optInt(i),pp==null?-1:pp.optInt(i,-1),sun==null?-1:sun.optInt(i,-1)});
      }
    }
    classify(n,precip);
    return n;
  }
  static long isoLocal(String s,int offsetSeconds){
    try{java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.parse(s).getTime()-offsetSeconds*1000L;}catch(Exception e){return 0;}
  }

  /** WMO weather code → words and the intensities the light uses. */
  static void classify(Now n,float precip){
    int c=n.code;String w;
    float rain=0,snow=0,fog=0,storm=0,cloud=n.cloud;
    if(c==0){w="Clear";cloud=Math.min(cloud,0.1f);}
    else if(c==1){w="Mostly Clear";}
    else if(c==2){w="Partly Cloudy";}
    else if(c==3){w="Cloudy";cloud=Math.max(cloud,0.85f);}
    else if(c==45||c==48){w="Fog";fog=0.85f;cloud=Math.max(cloud,0.7f);}
    else if(c>=51&&c<=57){w="Drizzle";rain=0.3f;cloud=Math.max(cloud,0.8f);}
    else if(c>=61&&c<=67){w=c==61?"Light Rain":c==65?"Heavy Rain":"Rain";rain=c==61?0.45f:c==65?1f:0.7f;cloud=Math.max(cloud,0.9f);}
    else if(c>=71&&c<=77){w=c==75?"Heavy Snow":"Snow";snow=c==71?0.45f:c==75?1f:0.7f;cloud=Math.max(cloud,0.9f);}
    else if(c>=80&&c<=82){w="Showers";rain=c==82?1f:0.6f;cloud=Math.max(cloud,0.8f);}
    else if(c==85||c==86){w="Snow Showers";snow=0.7f;cloud=Math.max(cloud,0.85f);}
    else if(c>=95){w="Thunderstorms";rain=0.9f;storm=1f;cloud=1f;}
    else w=c<0?"":"Cloudy";
    if(precip>0&&rain==0&&snow==0)rain=Math.min(1,precip/4f);
    n.condition=w;n.rain=rain;n.snow=snow;n.fog=fog;n.storm=storm;n.cloud=Math.max(0,Math.min(1,cloud));
  }

  /** adb preview: `am start -n dev.glint.launcher/.HomeActivity --es weather_preview rain` (clear|cloudy|rain|storm|snow|fog|off). */
  static void preview(Context c,String what){
    c.getSharedPreferences(PREFS,0).edit().putString("preview","off".equals(what)?null:what).apply();
    Now n=current;if(n==null)n=get(c);
    Now fresh;try{String raw=c.getSharedPreferences(PREFS,0).getString("json",null);fresh=raw==null?new Now():parse(new JSONObject(raw),n.place,n.at);}catch(Exception e){fresh=new Now();}
    fresh.place=n.place;applyPreview(c,fresh);current=fresh;notifyAll(fresh);
  }
  static void applyPreview(Context c,Now n){
    String p=c.getSharedPreferences(PREFS,0).getString("preview",null);if(p==null)return;
    int code;switch(p){case "clear":code=0;break;case "cloudy":code=3;break;case "rain":code=63;break;case "storm":code=95;break;case "snow":code=73;break;case "fog":code=45;break;default:return;}
    n.code=code;n.cloud=code==0?0:0.9f;classify(n,0);if(n.place.isEmpty())n.place="Preview";
  }
}
