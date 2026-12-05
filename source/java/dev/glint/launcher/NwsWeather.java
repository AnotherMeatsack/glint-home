package dev.glint.launcher;
import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
/** US hourly/daily forecast fallback when Open-Meteo is throttled. No account or API key. */
final class NwsWeather {
 static final Map<String,String> cache=new HashMap<>();static final Map<String,Long> at=new HashMap<>();
 static int code(String text){String s=text.toLowerCase(Locale.US);if(s.contains("thunder"))return 95;if(s.contains("sleet")||s.contains("freezing"))return 66;if(s.contains("snow"))return 73;if(s.contains("shower"))return 80;if(s.contains("rain"))return 63;if(s.contains("drizzle"))return 51;if(s.contains("fog"))return 45;if(s.contains("partly"))return 2;if(s.contains("mostly sunny")||s.contains("mostly clear"))return 1;if(s.contains("cloud"))return 3;return 0;}
 static float wind(String text){java.util.regex.Matcher match=java.util.regex.Pattern.compile("[0-9]+(?:\\.[0-9]+)?").matcher(text);float sum=0;int n=0;while(match.find()){sum+=Float.parseFloat(match.group());n++;}return n==0?0:sum/n*(text.contains("km")?1:1.609344f);}
 static float dir(String text){String[] names={"N","NNE","NE","ENE","E","ESE","SE","SSE","S","SSW","SW","WSW","W","WNW","NW","NNW"};for(int i=0;i<names.length;i++)if(names[i].equals(text))return i*22.5f;return 0;}
 static synchronized String forecast(double lat,double lon)throws Exception{
  String key=String.format(Locale.US,"%.1f,%.1f",lat,lon);if(cache.containsKey(key)&&System.currentTimeMillis()-at.get(key)<15*60_000)return cache.get(key);
  JSONObject point=new JSONObject(WeatherData.get("https://api.weather.gov/points/"+key));String url=point.getJSONObject("properties").getString("forecastHourly");if(!url.startsWith("https://api.weather.gov/"))throw new java.io.IOException("Weather forecast source unavailable");
  JSONArray periods=new JSONObject(WeatherData.get(url)).getJSONObject("properties").getJSONArray("periods");if(periods.length()==0)throw new java.io.IOException("Weather forecast is empty");
  JSONObject first=periods.getJSONObject(0);OffsetDateTime start=OffsetDateTime.parse(first.getString("startTime"));int offset=start.getOffset().getTotalSeconds();
  JSONObject hourly=new JSONObject(),daily=new JSONObject(),current=new JSONObject();JSONArray time=new JSONArray(),temp=new JSONArray(),codes=new JSONArray(),pop=new JSONArray(),day=new JSONArray(),winds=new JSONArray(),dirs=new JSONArray(),humidity=new JSONArray(),dew=new JSONArray();
  LinkedHashMap<String,float[]> days=new LinkedHashMap<>();
  for(int i=0;i<periods.length();i++){
   JSONObject period=periods.getJSONObject(i);OffsetDateTime moment=OffsetDateTime.parse(period.getString("startTime"));String date=moment.toLocalDate().toString();float t=(float)period.getDouble("temperature");if("F".equals(period.optString("temperatureUnit")))t=(t-32)*5/9f;int c=code(period.optString("shortForecast"));
   time.put(moment.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm",Locale.US)));temp.put(t);codes.put(c);day.put(period.optBoolean("isDaytime")?1:0);JSONObject chance=period.optJSONObject("probabilityOfPrecipitation");float chanceValue=chance==null?0:(float)chance.optDouble("value",0);pop.put(chanceValue);winds.put(wind(period.optString("windSpeed")));dirs.put(dir(period.optString("windDirection")));
   JSONObject rh=period.optJSONObject("relativeHumidity"),dp=period.optJSONObject("dewpoint");humidity.put(rh==null?JSONObject.NULL:rh.opt("value"));dew.put(dp==null?JSONObject.NULL:dp.opt("value"));
   float[] summary=days.get(date);if(summary==null){summary=new float[]{t,t,c,chanceValue};days.put(date,summary);}else{summary[0]=Math.max(summary[0],t);summary[1]=Math.min(summary[1],t);if(chanceValue>=summary[3]){summary[2]=c;summary[3]=chanceValue;}}
  }
  hourly.put("time",time).put("temperature_2m",temp).put("weather_code",codes).put("precipitation_probability",pop).put("is_day",day).put("wind_speed_10m",winds).put("wind_direction_10m",dirs).put("relative_humidity_2m",humidity).put("dew_point_2m",dew);
  JSONArray dates=new JSONArray(),hi=new JSONArray(),lo=new JSONArray(),dc=new JSONArray(),chance=new JSONArray(),rise=new JSONArray(),set=new JSONArray();TimeZone tz=TimeZone.getTimeZone(java.util.TimeZone.getTimeZone("GMT").getID());tz.setRawOffset(offset*1000);
  for(Map.Entry<String,float[]> entry:days.entrySet()){
   String date=entry.getKey();float[] v=entry.getValue();dates.put(date);hi.put(v[0]);lo.put(v[1]);dc.put((int)v[2]);chance.put(v[3]);long ms=LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.ofTotalSeconds(offset)).toEpochMilli();SunLight.Day sun=SunLight.day(ms,tz,new SunLight.Place("",lat,lon));
   rise.put(Instant.ofEpochMilli(sun.sunrise).atOffset(ZoneOffset.ofTotalSeconds(offset)).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm",Locale.US)));set.put(Instant.ofEpochMilli(sun.sunset).atOffset(ZoneOffset.ofTotalSeconds(offset)).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm",Locale.US)));
  }
  daily.put("time",dates).put("temperature_2m_max",hi).put("temperature_2m_min",lo).put("weather_code",dc).put("precipitation_probability_max",chance).put("sunrise",rise).put("sunset",set);
  current.put("summary",first.optString("shortForecast")).put("temperature_2m",temp.get(0)).put("weather_code",codes.get(0)).put("is_day",day.get(0)).put("wind_speed_10m",winds.get(0)).put("wind_direction_10m",dirs.get(0)).put("relative_humidity_2m",humidity.get(0)).put("cloud_cover",code(first.optString("shortForecast"))==0?0:60);
  String out=new JSONObject().put("provider","nws").put("utc_offset_seconds",offset).put("current",current).put("hourly",hourly).put("daily",daily).toString();cache.put(key,out);at.put(key,System.currentTimeMillis());return out;
 }
}
