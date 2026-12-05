package dev.glint.launcher;

import android.content.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * Data for the Weather app, from Open-Meteo (free, no account, no key).
 * Only coordinates rounded to 0.1° (about 10 km) and typed search text ever leave the phone. "My Location" uses the
 * same coarse position as {@link WeatherFeed}. Responses are cached per place for 30 minutes so the app opens instantly,
 * and an older cache is still shown when the network is unavailable.
 * Values are fetched in metric and converted for display by {@link Units}, so switching °F/°C never needs the network.
 */
final class WeatherData {
  private WeatherData(){}
  static final String PREFS="weather_app";
  static final long FRESH=30*60_000L,HOUR=3_600_000L,DAY=86_400_000L;
  static final ExecutorService IO=Executors.newFixedThreadPool(3,r->{Thread t=new Thread(r,"Weather");t.setPriority(Thread.NORM_PRIORITY-1);return t;});
  static final ExecutorService SEARCH=Executors.newFixedThreadPool(2);
  static final Object SEARCH_LOCK=new Object();
  static HttpURLConnection searchConnection;
  static final Map<String,ArrayList<Place>> searchCache=new LinkedHashMap<>();
  static volatile long forecastBackoff;
  static final Set<String> airPending=new HashSet<>();
  static final Handler MAIN=new Handler(Looper.getMainLooper());

  // ==========================================================================================
  // Conditions (WMO weather codes)
  // ==========================================================================================

  static final int K_CLEAR=0,K_MOSTLY_CLEAR=1,K_PARTLY=2,K_CLOUDY=3,K_FOG=4,K_DRIZZLE=5,K_RAIN=6,K_HEAVY_RAIN=7,K_SNOW=8,K_HEAVY_SNOW=9,K_SLEET=10,K_THUNDER=11;

  static int kind(int c){
    if(c<=0)return K_CLEAR;if(c==1)return K_MOSTLY_CLEAR;if(c==2)return K_PARTLY;if(c==3)return K_CLOUDY;
    if(c==45||c==48)return K_FOG;if(c>=51&&c<=55)return K_DRIZZLE;if(c==56||c==57||c==66||c==67)return K_SLEET;
    if(c==61||c==63||c==80||c==81)return K_RAIN;if(c==65||c==82)return K_HEAVY_RAIN;
    if(c==71||c==73||c==77||c==85)return K_SNOW;if(c==75||c==86)return K_HEAVY_SNOW;
    if(c>=95)return K_THUNDER;return K_CLOUDY;
  }

  static String words(int c,boolean day){
    switch(c){
      case 0:return day?"Sunny":"Clear";
      case 1:return day?"Mostly Sunny":"Mostly Clear";
      case 2:return "Partly Cloudy";case 3:return "Cloudy";
      case 45:case 48:return "Foggy";
      case 51:case 53:case 55:return "Drizzle";case 56:case 57:return "Freezing Drizzle";
      case 61:return "Light Rain";case 63:return "Rain";case 65:return "Heavy Rain";case 66:case 67:return "Freezing Rain";
      case 71:return "Light Snow";case 73:return "Snow";case 75:return "Heavy Snow";case 77:return "Flurries";
      case 80:return "Showers";case 81:return "Rain Showers";case 82:return "Heavy Showers";
      case 85:case 86:return "Snow Showers";
      case 95:return "Thunderstorms";case 96:case 99:return "Severe Thunderstorms";
      default:return c<0?"":"Cloudy";
    }
  }
  static boolean wet(int c){return kind(c)>=K_DRIZZLE;}
  static String precipNoun(int c){int k=kind(c);return k==K_SNOW||k==K_HEAVY_SNOW?"Snow":k==K_SLEET?"Sleet":k==K_THUNDER?"Storms":k==K_DRIZZLE?"Drizzle":"Rain";}
  /** Coarse groups, for "X expected around 9 PM": a change within a group is not news. */
  static int group(int c){int k=kind(c);switch(k){case K_CLEAR:case K_MOSTLY_CLEAR:return 0;case K_PARTLY:return 1;case K_CLOUDY:return 2;case K_FOG:return 3;case K_DRIZZLE:case K_RAIN:case K_HEAVY_RAIN:return 4;case K_SNOW:case K_HEAVY_SNOW:return 5;case K_SLEET:return 6;default:return 7;}}
  static String phrase(int c,boolean day){
    switch(group(c)){case 0:return day?"Sunny conditions":"Clear conditions";case 1:return "Partly cloudy conditions";case 2:return "Cloudy conditions";case 3:return "Foggy conditions";
      case 4:return kind(c)==K_DRIZZLE?"Drizzle":"Rain";case 5:return "Snow";case 6:return "Sleet";default:return "Thunderstorms";}
  }

  // ==========================================================================================
  // Units and formatting
  // ==========================================================================================

  static final class Units {
    boolean f,imperial,h24;
    int temp(float c){return Math.round(f?c*9f/5f+32f:c);}
    String deg(float c){return temp(c)+"°";}
    float tempValue(float c){return f?c*9f/5f+32f:c;}
    String windUnit(){return imperial?"mph":"km/h";}
    float wind(float kmh){return imperial?kmh/1.609344f:kmh;}
    String windText(float kmh){return Math.round(wind(kmh))+" "+windUnit();}
    float precipValue(float mm){return imperial?mm/25.4f:mm;}
    String precip(float mm){
      if(imperial){float v=mm/25.4f;if(mm<=0)return "0″";if(v<0.01f)return "<0.01″";return String.format(Locale.US,v<10?"%.2f″":"%.1f″",v).replace(".00″","″");}
      if(mm<=0)return "0 mm";if(mm<0.1f)return "<0.1 mm";return (mm<10?String.format(Locale.US,"%.1f",mm):String.valueOf(Math.round(mm)))+" mm";
    }
    float visValue(float m){return imperial?m/1609.344f:m/1000f;}
    String vis(float m){float v=visValue(m);String n=v<10?String.format(Locale.US,"%.1f",v):String.valueOf(Math.round(v));if(n.endsWith(".0"))n=n.substring(0,n.length()-2);return n+(imperial?" mi":" km");}
    float presValue(float hPa){return imperial?hPa*0.0295300f:hPa;}
    String pressure(float hPa){return imperial?String.format(Locale.US,"%.2f",hPa*0.0295300f):String.valueOf(Math.round(hPa));}
    String presUnit(){return imperial?"inHg":"hPa";}
    /** "10PM" (hourly strip) or "22". */
    String hour(int h){if(h24)return (h<10?"0":"")+h;int k=h%12;return (k==0?12:k)+(h<12?"AM":"PM");}
    /** "9 PM", for sentences. */
    String hourWords(int h){if(h24)return (h<10?"0":"")+h+":00";int k=h%12;return (k==0?12:k)+(h<12?" AM":" PM");}
    /** "6:42AM" from minutes after local midnight. */
    String clock(int minutes){int h=(minutes/60)%24,m=minutes%60;if(h24)return (h<10?"0":"")+h+":"+(m<10?"0":"")+m;int k=h%12;return (k==0?12:k)+":"+(m<10?"0":"")+m+(h<12?"AM":"PM");}
  }

  static Units units(Context c){
    String cc=Locale.getDefault().getCountry();
    boolean us="US".equals(cc)||"LR".equals(cc)||"MM".equals(cc)||"PR".equals(cc)||"BS".equals(cc)||"KY".equals(cc)||"PW".equals(cc);
    String pref=c.getSharedPreferences(PREFS,0).getString("unit",null);
    Units u=new Units();u.f=pref==null?us:"F".equals(pref);u.imperial=u.f;
    try{u.h24=android.text.format.DateFormat.is24HourFormat(c);}catch(Exception ignored){}
    return u;
  }
  static void setFahrenheit(Context c,boolean f){c.getSharedPreferences(PREFS,0).edit().putString("unit",f?"F":"C").apply();}

  static final String[] DOW={"Sun","Mon","Tue","Wed","Thu","Fri","Sat"};
  static final String[] DOW_LONG={"Sunday","Monday","Tuesday","Wednesday","Thursday","Friday","Saturday"};
  static final String[] DOW_LETTER={"S","M","T","W","T","F","S"};

  // ==========================================================================================
  // Places
  // ==========================================================================================

  static final class Place {
    String name="",region="";double lat=Double.NaN,lon=Double.NaN;boolean here,approx;
    String id(){return here?"here":String.format(Locale.US,"%.1f,%.1f",lat,lon);}
    String title(){return here?"My Location":name;}
    boolean located(){return !Double.isNaN(lat)&&!Double.isNaN(lon);}
    JSONObject json(){JSONObject o=new JSONObject();try{o.put("name",name).put("region",region).put("lat",lat).put("lon",lon);}catch(JSONException ignored){}return o;}
    static Place from(JSONObject o){Place p=new Place();p.name=o.optString("name");p.region=o.optString("region");p.lat=o.optDouble("lat");p.lon=o.optDouble("lon");return p;}
  }

  /** "My Location" first, then the saved places in the user's order. */
  static ArrayList<Place> places(Context c){
    ArrayList<Place> out=new ArrayList<>();SharedPreferences p=c.getSharedPreferences(PREFS,0);
    Place here=new Place();here.here=true;here.name=p.getString("here_name","");here.approx=p.getBoolean("here_approx",false);
    if(p.contains("here_lat")){here.lat=p.getFloat("here_lat",0);here.lon=p.getFloat("here_lon",0);}
    out.add(here);
    try{JSONArray a=new JSONArray(p.getString("places","[]"));for(int i=0;i<a.length();i++)out.add(Place.from(a.getJSONObject(i)));}catch(Exception ignored){}
    return out;
  }
  static void save(Context c,List<Place> list){JSONArray a=new JSONArray();for(Place p:list)if(!p.here)a.put(p.json());c.getSharedPreferences(PREFS,0).edit().putString("places",a.toString()).apply();}

  // ==========================================================================================
  // Forecast
  // ==========================================================================================

  static final class Forecast {
    Place place;String summary="";boolean limited;long fetched;int offset;   // seconds east of UTC (Open-Meteo's fixed offset for the response)
    // Now
    float temp,feels,hum,dew,wind,dir,gust,pres,vis,uv,cloud,precip;int code=-1;boolean day=true;
    // Hourly, from local midnight yesterday (24 per day: the response uses one fixed offset)
    int n;long[] ht;int[] hHour,hCode;boolean[] hDay;
    float[] hTemp,hFeels,hPop,hPrecip,hUv,hWind,hDir,hGust,hHum,hDew,hVis,hPres,hCloud;
    // Daily, from yesterday
    int days;long[] dt;int[] dDow,dDom,dCode,riseMin,setMin;float[] dMax,dMin,dPop,dPrecip,dUv;long[] rise,set;
    // Every 15 minutes, the next two hours
    int m;long[] mt;float[] mp;
    float aqi=-1,pm25=-1;

    boolean valid(){return code>=0&&n>0&&days>0;}
    int hourAt(long t){if(n==0)return 0;int i=(int)Math.floor((t-ht[0])/(double)HOUR);return Math.max(0,Math.min(n-1,i));}
    int nowHour(){return hourAt(System.currentTimeMillis());}
    int dayAt(long t){if(days==0)return 0;int i=(int)Math.floor((t-dt[0])/(double)DAY);return Math.max(0,Math.min(days-1,i));}
    int today(){return dayAt(System.currentTimeMillis());}
    int dayOfHour(int h){return n==0?0:dayAt(ht[Math.max(0,Math.min(n-1,h))]);}
    /** Minutes past local midnight, now. */
    int localMinutes(){long l=System.currentTimeMillis()+offset*1000L;return (int)(((l%DAY)+DAY)%DAY/60000L);}
    float lowOf(int from,int count){float v=Float.MAX_VALUE;for(int d=from;d<Math.min(days,from+count);d++)v=Math.min(v,dMin[d]);return v;}
    float highOf(int from,int count){float v=-Float.MAX_VALUE;for(int d=from;d<Math.min(days,from+count);d++)v=Math.max(v,dMax[d]);return v;}
    String dayName(int d){int t=today();return d==t?"Today":d==t+1?"Tomorrow":DOW_LONG[dDow[d]];}
    String dayShort(int d){return d==today()?"Today":DOW[dDow[d]];}
  }

  static long local(String s,int offset){
    if(s==null||s.length()<10)return 0;
    try{int y=num(s,0,4),mo=num(s,5,2),d=num(s,8,2),h=0,mi=0;if(s.length()>=16){h=num(s,11,2);mi=num(s,14,2);}
      return (civil(y,mo,d)*86400L+h*3600L+mi*60L-offset)*1000L;}catch(Exception e){return 0;}
  }
  static int num(String s,int at,int len){int v=0;for(int i=at;i<at+len;i++){char ch=s.charAt(i);if(ch<'0'||ch>'9')throw new NumberFormatException();v=v*10+(ch-'0');}return v;}
  /** Days since 1970-01-01 for a civil date (Howard Hinnant's algorithm). */
  static long civil(int y,int m,int d){y-=m<=2?1:0;long era=(y>=0?y:y-399)/400;long yoe=y-era*400;long doy=(153*(m+(m>2?-3:9))+2)/5+d-1;long doe=yoe*365+yoe/4-yoe/100+doy;return era*146097+doe-719468;}
  static int minutesOf(String s){try{return s.length()>=16?num(s,11,2)*60+num(s,14,2):0;}catch(Exception e){return 0;}}

  static float[] floats(JSONObject o,String k,int n){
    float[] a=new float[n];JSONArray arr=o==null?null:o.optJSONArray(k);float last=Float.NaN;
    for(int i=0;i<n;i++){double v=arr==null||i>=arr.length()||arr.isNull(i)?Double.NaN:arr.optDouble(i);if(Double.isNaN(v))a[i]=last;else{a[i]=(float)v;last=a[i];}}
    // Leading gaps take the first real value.
    float first=0;for(int i=0;i<n;i++)if(!Float.isNaN(a[i])){first=a[i];break;}
    for(int i=0;i<n;i++)if(Float.isNaN(a[i]))a[i]=first;
    return a;
  }
  static int[] ints(JSONObject o,String k,int n){int[] a=new int[n];JSONArray arr=o==null?null:o.optJSONArray(k);for(int i=0;i<n;i++)a[i]=arr==null||i>=arr.length()?0:arr.optInt(i,0);return a;}

  static Forecast parse(JSONObject j,JSONObject air,Place place,long fetched){
    Forecast f=new Forecast();f.limited="nws".equals(j.optString("provider"));f.place=place;f.fetched=fetched;f.offset=j.optInt("utc_offset_seconds",0);int off=f.offset;
    JSONObject h=j.optJSONObject("hourly");
    if(h!=null){
      JSONArray t=h.optJSONArray("time");int n=t==null?0:t.length();f.n=n;f.ht=new long[n];f.hHour=new int[n];
      for(int i=0;i<n;i++){String s=t.optString(i);f.ht[i]=local(s,off);f.hHour[i]=minutesOf(s)/60;}
      f.hTemp=floats(h,"temperature_2m",n);f.hFeels=floats(h,"apparent_temperature",n);f.hPop=floats(h,"precipitation_probability",n);f.hPrecip=floats(h,"precipitation",n);
      f.hUv=floats(h,"uv_index",n);f.hWind=floats(h,"wind_speed_10m",n);f.hDir=floats(h,"wind_direction_10m",n);f.hGust=floats(h,"wind_gusts_10m",n);
      f.hHum=floats(h,"relative_humidity_2m",n);f.hDew=floats(h,"dew_point_2m",n);f.hVis=floats(h,"visibility",n);f.hPres=floats(h,"pressure_msl",n);f.hCloud=floats(h,"cloud_cover",n);
      f.hCode=ints(h,"weather_code",n);int[] isDay=ints(h,"is_day",n);f.hDay=new boolean[n];for(int i=0;i<n;i++)f.hDay[i]=isDay[i]==1;
    }
    JSONObject d=j.optJSONObject("daily");
    if(d!=null){
      JSONArray t=d.optJSONArray("time");int n=t==null?0:t.length();f.days=n;
      f.dt=new long[n];f.dDow=new int[n];f.dDom=new int[n];f.rise=new long[n];f.set=new long[n];f.riseMin=new int[n];f.setMin=new int[n];
      JSONArray sr=d.optJSONArray("sunrise"),ss=d.optJSONArray("sunset");
      for(int i=0;i<n;i++){String s=t.optString(i);f.dt[i]=local(s,off);long days=(f.dt[i]/1000L+off)/86400L;f.dDow[i]=(int)(((days+4)%7+7)%7);
        try{f.dDom[i]=num(s,8,2);}catch(Exception e){f.dDom[i]=1;}
        String a=sr==null?null:sr.optString(i,null),b=ss==null?null:ss.optString(i,null);
        f.rise[i]=a==null?0:local(a,off);f.set[i]=b==null?0:local(b,off);f.riseMin[i]=a==null?360:minutesOf(a);f.setMin[i]=b==null?1080:minutesOf(b);}
      f.dCode=ints(d,"weather_code",n);f.dMax=floats(d,"temperature_2m_max",n);f.dMin=floats(d,"temperature_2m_min",n);
      f.dPop=floats(d,"precipitation_probability_max",n);f.dPrecip=floats(d,"precipitation_sum",n);f.dUv=floats(d,"uv_index_max",n);
    }
    JSONObject q=j.optJSONObject("minutely_15");
    if(q!=null){JSONArray t=q.optJSONArray("time");int n=t==null?0:t.length();f.m=n;f.mt=new long[n];for(int i=0;i<n;i++)f.mt[i]=local(t.optString(i),off);f.mp=floats(q,"precipitation",n);}
    JSONObject c=j.optJSONObject("current");
    if(c!=null&&f.n>0){
      f.summary=c.optString("summary","");int i=f.nowHour();
      f.code=c.optInt("weather_code",f.hCode[i]);f.temp=(float)c.optDouble("temperature_2m",f.hTemp[i]);f.feels=(float)c.optDouble("apparent_temperature",f.hFeels[i]);
      f.hum=(float)c.optDouble("relative_humidity_2m",f.hHum[i]);f.wind=(float)c.optDouble("wind_speed_10m",f.hWind[i]);f.dir=(float)c.optDouble("wind_direction_10m",f.hDir[i]);
      f.gust=(float)c.optDouble("wind_gusts_10m",f.hGust[i]);f.pres=(float)c.optDouble("pressure_msl",f.hPres[i]);f.cloud=(float)c.optDouble("cloud_cover",f.hCloud[i]);
      f.precip=(float)c.optDouble("precipitation",0);f.day=c.optInt("is_day",f.hDay[i]?1:0)==1;
      f.dew=f.hDew[i];f.vis=f.hVis[i];
      // UV changes quickly through the hour: interpolate toward the next one.
      float frac=Math.max(0,Math.min(1,(System.currentTimeMillis()-f.ht[i])/(float)HOUR));
      f.uv=i+1<f.n?f.hUv[i]+(f.hUv[i+1]-f.hUv[i])*frac:f.hUv[i];
    }
    if(air!=null){JSONObject a=air.optJSONObject("current");if(a!=null){f.aqi=(float)a.optDouble("us_aqi",-1);f.pm25=(float)a.optDouble("pm2_5",-1);if(Float.isNaN(f.aqi))f.aqi=-1;if(Float.isNaN(f.pm25))f.pm25=-1;}}
    return f;
  }

  // ==========================================================================================
  // Fetching and the cache
  // ==========================================================================================

  interface Done{void done(Forecast f);}
  interface Found{void found(ArrayList<Place> results);}
  static final HashMap<String,Forecast> memo=new HashMap<>();

  static String forecastUrl(double lat,double lon,boolean minutely){
    return String.format(Locale.US,"https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f",lat,lon)
      +"&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,cloud_cover,precipitation,is_day,wind_speed_10m,wind_direction_10m,wind_gusts_10m,pressure_msl"
      +"&hourly=temperature_2m,apparent_temperature,weather_code,precipitation_probability,precipitation,uv_index,wind_speed_10m,wind_direction_10m,wind_gusts_10m,relative_humidity_2m,dew_point_2m,visibility,pressure_msl,is_day,cloud_cover"
      +"&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,sunrise,sunset,uv_index_max"
      +(minutely?"&minutely_15=precipitation&forecast_minutely_15=12&past_minutely_15=1":"")
      +"&timezone=auto&past_days=1&forecast_days=10";
  }
  static String airUrl(double lat,double lon){return String.format(Locale.US,"https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.1f&longitude=%.1f&current=us_aqi,pm2_5&timezone=auto",lat,lon);}

  static String get(String url)throws IOException{
    HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();
    h.setConnectTimeout(8000);h.setReadTimeout(12000);h.setRequestProperty("User-Agent","Glint/1.3 (https://github.com/AnotherMeatsack/glint-home)");h.setUseCaches(false);
    try{
      int code=h.getResponseCode();if(code!=200)throw new IOException("HTTP "+code);
      ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[16384];
      try(InputStream in=h.getInputStream()){int r;while((r=in.read(buf))>0){out.write(buf,0,r);if(out.size()>4<<20)throw new IOException("Too large");}}
      return out.toString("UTF-8");
    }finally{h.disconnect();}
  }

  static String fetchForecast(double lat,double lon)throws Exception{
    Exception primary=null;
    if(System.currentTimeMillis()>=forecastBackoff)try{
      try{return get(forecastUrl(lat,lon,true));}catch(IOException e){if(String.valueOf(e.getMessage()).contains("400"))return get(forecastUrl(lat,lon,false));throw e;}
    }catch(Exception e){primary=e;if(String.valueOf(e.getMessage()).contains("429"))forecastBackoff=System.currentTimeMillis()+30*60_000;}
    try{return NwsWeather.forecast(lat,lon);}catch(Exception fallback){if(primary!=null)throw primary;throw fallback;}
  }

  /** The cached forecast for a place (any age), parsed once; null when there is none. */
  static Forecast cached(Context c,Place p){
    if(p.here&&!p.located())return null;
    String id=p.id();
    synchronized(memo){Forecast m=memo.get(id);if(m!=null){m.place=p;return m;}}
    SharedPreferences s=c.getSharedPreferences(PREFS,0);String raw=s.getString("f:"+id,null);if(raw==null)return null;
    try{String air=s.getString("a:"+id,null);Forecast f=parse(new JSONObject(raw),air==null?null:new JSONObject(air),p,s.getLong("t:"+id,0));synchronized(memo){memo.put(id,f);}return f;}catch(Exception e){return null;}
  }
  static boolean fresh(Context c,Place p){return p.located()&&System.currentTimeMillis()-c.getSharedPreferences(PREFS,0).getLong("t:"+p.id(),0)<FRESH;}

  /**
   * Refreshes a place in the background (when older than 30 minutes, or forced) and calls back on the main thread
   * with the newest forecast, or the cached one when offline (null if there is none). For "My Location" the coarse
   * position and its city name are resolved first and stored on the place.
   */
  static void load(Context c,Place p,boolean force,Done done){
    Context app=c.getApplicationContext();
    final double plat=p.lat,plon=p.lon;final boolean here=p.here;
    IO.execute(()->{
      double lat=plat,lon=plon;String name=null;boolean approx=false;
      if(here){
        double[] pos=WeatherFeed.position(app);lat=pos[0];lon=pos[1];approx=pos[2]==0;
        boolean moved=Double.isNaN(plat)||Math.abs(lat-plat)>0.04||Math.abs(lon-plon)>0.04;
        String known=app.getSharedPreferences(PREFS,0).getString("here_name","");
        name=moved||known.isEmpty()?WeatherFeed.placeName(app,pos):known;
        if(name==null||name.isEmpty())name=known;
        app.getSharedPreferences(PREFS,0).edit().putFloat("here_lat",(float)lat).putFloat("here_lon",(float)lon).putString("here_name",name).putBoolean("here_approx",approx).apply();
      }
      if(Double.isNaN(lat)||Double.isNaN(lon)){MAIN.post(()->done.done(null));return;}
      final double flat=lat,flon=lon;final String fname=name;final boolean fapprox=approx;
      Runnable place=()->{if(here){p.lat=flat;p.lon=flon;if(fname!=null)p.name=fname;p.approx=fapprox;}};
      String id=here?"here":String.format(Locale.US,"%.1f,%.1f",lat,lon);
      SharedPreferences s=app.getSharedPreferences(PREFS,0);
      boolean stale=System.currentTimeMillis()-s.getLong("t:"+id,0)>=FRESH;
      if(here&&(Math.abs(s.getFloat("hf_lat",999)-lat)>0.04||Math.abs(s.getFloat("hf_lon",999)-lon)>0.04))stale=true;
      Forecast result=null;
      if(force||stale||!s.contains("f:"+id)){
        try{
          String fj;
          fj=fetchForecast(lat,lon);
          String aj=s.getString("a:"+id,null);
          JSONObject fo=new JSONObject(fj),ao=aj==null?null:new JSONObject(aj);
          long now=System.currentTimeMillis();
          Forecast verified=parse(fo,ao,p,now);if(!verified.valid())throw new IOException("Forecast data is temporarily unavailable");
          SharedPreferences.Editor e=s.edit().putString("f:"+id,fj).putLong("t:"+id,now);if(aj!=null)e.putString("a:"+id,aj);
          if(here)e.putFloat("hf_lat",(float)lat).putFloat("hf_lon",(float)lon);
          e.apply();
          result=parse(fo,ao,p,now);synchronized(memo){memo.put(id,result);}
        }catch(Exception e){android.util.Log.i("GlintWeather","refresh failed: "+e);}
      }
      if(result==null){
        String raw=s.getString("f:"+id,null);
        if(raw!=null)try{synchronized(memo){result=memo.get(id);}if(result==null){String air=s.getString("a:"+id,null);result=parse(new JSONObject(raw),air==null?null:new JSONObject(air),p,s.getLong("t:"+id,0));synchronized(memo){memo.put(id,result);}}}catch(Exception ignored){}
      }
      Forecast out=result;
      MAIN.post(()->{place.run();if(out!=null)out.place=p;done.done(out);});
      if(out!=null&&!out.limited&&System.currentTimeMillis()-s.getLong("air_attempt:"+id,0)>=FRESH){
        boolean fetch;synchronized(airPending){fetch=airPending.add(id);}if(fetch){s.edit().putLong("air_attempt:"+id,System.currentTimeMillis()).apply();IO.execute(()->{try{String raw=get(airUrl(flat,flon));JSONObject air=new JSONObject(raw).optJSONObject("current");if(air!=null){float aqi=(float)air.optDouble("us_aqi",-1),pm=(float)air.optDouble("pm2_5",-1);s.edit().putString("a:"+id,raw).apply();MAIN.post(()->{out.aqi=aqi;out.pm25=pm;done.done(out);});}}catch(Exception ignored){}finally{synchronized(airPending){airPending.remove(id);}}});}
      }
    });
  }

  static String searchGet(String url,int token)throws IOException{
    HttpURLConnection connection=(HttpURLConnection)new URL(url).openConnection();connection.setConnectTimeout(4000);connection.setReadTimeout(5000);connection.setRequestProperty("User-Agent","Glint/1.3");
    synchronized(SEARCH_LOCK){if(token!=searches.get()){connection.disconnect();throw new InterruptedIOException();}searchConnection=connection;}
    try{if(connection.getResponseCode()!=200)throw new IOException("City search is temporarily unavailable");try(InputStream in=connection.getInputStream()){return new String(HomeImport.read(in,1<<20),java.nio.charset.StandardCharsets.UTF_8);}}finally{synchronized(SEARCH_LOCK){if(searchConnection==connection)searchConnection=null;}connection.disconnect();}
  }

  static final java.util.concurrent.atomic.AtomicInteger searches=new java.util.concurrent.atomic.AtomicInteger();
  /** City search. Only the typed text is sent. Results arrive on the main thread; stale searches are dropped. */
  static void search(String text,Found found){
    int token;HttpURLConnection old;synchronized(SEARCH_LOCK){token=searches.incrementAndGet();old=searchConnection;searchConnection=null;}if(old!=null)old.disconnect();String q=text.trim();
    if(q.length()<2){found.found(new ArrayList<>());return;}
    final String key=q.toLowerCase(Locale.ROOT);synchronized(searchCache){ArrayList<Place> cached=searchCache.get(key);if(cached!=null){found.found(new ArrayList<>(cached));return;}}
    SEARCH.execute(()->{
      if(token!=searches.get())return;
      ArrayList<Place> out=new ArrayList<>();
      try{
        JSONObject j=new JSONObject(searchGet("https://geocoding-api.open-meteo.com/v1/search?count=12&language=en&format=json&name="+URLEncoder.encode(q,"UTF-8"),token));
        JSONArray a=j.optJSONArray("results");
        for(int i=0;a!=null&&i<a.length();i++){
          JSONObject o=a.getJSONObject(i);Place p=new Place();p.name=o.optString("name");
          String admin=o.optString("admin1",""),country=o.optString("country","");
          p.region=admin.isEmpty()?country:country.isEmpty()?admin:admin+", "+country;
          p.lat=Math.round(o.optDouble("latitude")*10)/10.0;p.lon=Math.round(o.optDouble("longitude")*10)/10.0;
          if(!p.name.isEmpty()&&p.located())out.add(p);
        }
      }catch(Exception e){android.util.Log.i("GlintWeather","search failed: "+e);}
      if(!out.isEmpty())synchronized(searchCache){if(searchCache.size()>=24)searchCache.remove(searchCache.keySet().iterator().next());searchCache.put(key,new ArrayList<>(out));}
      MAIN.post(()->{if(token==searches.get())found.found(out);});
    });
  }

  // ==========================================================================================
  // Words
  // ==========================================================================================

  /** iPhone-style summary: the next change in conditions over the coming day, then notable gusts. */
  static String summary(Forecast f,Units u){
    if(!f.valid())return "";
    int i=f.nowHour();int g0=group(f.code);String s=null;
    for(int j=i+1;j<Math.min(f.n,i+24);j++){
      if(group(f.hCode[j])!=g0){s=phrase(f.hCode[j],f.hDay[j])+" expected around "+u.hourWords(f.hHour[j])+".";break;}
    }
    if(s==null)s=phrase(f.code,f.day)+" will continue for the rest of the day.";
    float gust=0;for(int j=i;j<Math.min(f.n,i+24);j++)gust=Math.max(gust,f.hGust[j]);
    if(gust>=30)s+=" Wind gusts are up to "+u.windText(gust)+".";
    return s;
  }

  /** A paragraph for one day in the detail sheet. */
  static String daySummary(Forecast f,int d,Units u){
    if(!f.valid())return "";
    StringBuilder b=new StringBuilder();String when=d==f.today()?"Today":d==f.today()+1?"Tomorrow":DOW_LONG[f.dDow[d]];
    b.append(when).append(", ").append(words(f.dCode[d],true).toLowerCase(Locale.US)).append(" with a high of ").append(u.deg(f.dMax[d])).append(" and a low of ").append(u.deg(f.dMin[d])).append(". ");
    if(f.dPop[d]>=20)b.append("The chance of precipitation is ").append(Math.round(f.dPop[d])).append("%").append(f.dPrecip[d]>0?", with "+u.precip(f.dPrecip[d])+" expected":"").append(". ");
    else b.append("Precipitation is unlikely. ");
    float gust=0;for(int h=d*24;h<Math.min(f.n,d*24+24);h++)gust=Math.max(gust,f.hGust[h]);
    if(gust>=30)b.append("Gusts up to ").append(u.windText(gust)).append(". ");
    if(f.dUv[d]>=6)b.append("The UV index peaks at ").append(Math.round(f.dUv[d])).append(", which is ").append(uvLevel(f.dUv[d]).toLowerCase(Locale.US)).append(".");
    return b.toString().trim();
  }

  static String uvLevel(float uv){return uv<3?"Low":uv<6?"Moderate":uv<8?"High":uv<11?"Very High":"Extreme";}
  static String aqiLevel(float a){return a<=50?"Good":a<=100?"Moderate":a<=150?"Unhealthy for Sensitive Groups":a<=200?"Unhealthy":a<=300?"Very Unhealthy":"Hazardous";}
  static String compass(float deg){String[] p={"N","NNE","NE","ENE","E","ESE","SE","SSE","S","SSW","SW","WSW","W","WNW","NW","NNW"};return p[Math.round(((deg%360)+360)%360/22.5f)%16];}

  /** Precipitation in the next two hours, interpolated to 5-minute steps (mm per hour). Returns the step count. */
  static int nextTwoHours(Forecast f,float[] out){
    if(f.m==0)return 0;long now=System.currentTimeMillis();int steps=Math.min(out.length,24);
    for(int k=0;k<steps;k++){
      long t=now+k*300_000L;float v=0;
      for(int i=0;i<f.m-1;i++)if(t>=f.mt[i]&&t<f.mt[i+1]){float a=(t-f.mt[i])/(float)(f.mt[i+1]-f.mt[i]);v=f.mp[i]+(f.mp[i+1]-f.mp[i])*a;break;}
      if(t>=f.mt[f.m-1])v=f.mp[f.m-1];
      out[k]=Math.max(0,v*4f);
    }
    return steps;
  }
  static boolean rainSoon(Forecast f){float[] v=new float[24];int n=nextTwoHours(f,v);for(int i=0;i<n;i++)if(v[i]>=0.1f)return true;return false;}
  static String nextHourText(Forecast f){
    float[] v=new float[24];int n=nextTwoHours(f,v);String noun=precipNoun(wet(f.code)?f.code:nextWetCode(f));
    if(n==0)return "";
    boolean now=v[0]>=0.1f;
    for(int i=1;i<n;i++){
      boolean on=v[i]>=0.1f;
      if(on!=now){int min=i*5;return now?noun+" stopping in "+(min<10?"a few":"~"+min)+" min":noun+" starting in "+(min<10?"a few":"~"+min)+" min";}
    }
    return now?noun+" for the next two hours":"No precipitation expected";
  }
  static int nextWetCode(Forecast f){int i=f.nowHour();for(int j=i;j<Math.min(f.n,i+3);j++)if(wet(f.hCode[j]))return f.hCode[j];return 61;}
}
