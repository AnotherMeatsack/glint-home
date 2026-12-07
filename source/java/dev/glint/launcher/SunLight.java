package dev.glint.launcher;

import android.graphics.Color;
import java.util.*;

/**
 * The real sun, without location permission: solar elevation for the time zone's reference city
 * (NOAA approximation, accurate to well under a degree), mapped to a photographer's light palette.
 */
final class SunLight {
  private SunLight(){}

  static final class Place{final String name;final double lat,lon;Place(String n,double la,double lo){name=n;lat=la;lon=lo;}}

  static final class Light {
    float elevation;boolean morning;String phase;
    int key,fill,shadow,accent;   // light-leak colours (key = brightest source)
    float exposure;               // 0…1 overall intensity
  }

  static final class Day {
    long sunrise,sunset,goldenMorningEnd,goldenEveningStart,blueEveningEnd,blueMorningStart;Place place;
  }

  static Place place(TimeZone tz){
    switch(tz.getID()){
      case "America/Los_Angeles":case "US/Pacific":return new Place("Los Angeles",34.05,-118.24);
      case "America/New_York":case "US/Eastern":return new Place("New York",40.71,-74.01);
      case "America/Chicago":case "US/Central":return new Place("Chicago",41.88,-87.63);
      case "America/Denver":case "US/Mountain":return new Place("Denver",39.74,-104.99);
      case "America/Phoenix":return new Place("Phoenix",33.45,-112.07);
      case "America/Anchorage":return new Place("Anchorage",61.22,-149.90);
      case "Pacific/Honolulu":return new Place("Honolulu",21.31,-157.86);
      case "America/Mexico_City":return new Place("Mexico City",19.43,-99.13);
      case "America/Toronto":return new Place("Toronto",43.65,-79.38);
      case "America/Vancouver":return new Place("Vancouver",49.28,-123.12);
      case "Europe/London":return new Place("London",51.51,-0.13);
      case "Europe/Paris":return new Place("Paris",48.86,2.35);
      case "Europe/Berlin":return new Place("Berlin",52.52,13.40);
      case "Europe/Rome":return new Place("Rome",41.90,12.50);
      case "Europe/Madrid":return new Place("Madrid",40.42,-3.70);
      case "Asia/Tokyo":return new Place("Tokyo",35.68,139.69);
      case "Asia/Seoul":return new Place("Seoul",37.57,126.98);
      case "Asia/Shanghai":return new Place("Shanghai",31.23,121.47);
      case "Asia/Kolkata":return new Place("Mumbai",19.08,72.88);
      case "Asia/Dubai":return new Place("Dubai",25.20,55.27);
      case "Australia/Sydney":return new Place("Sydney",-33.87,151.21);
      default:
        double lon=tz.getRawOffset()/3_600_000d*15;
        return new Place(tz.getDisplayName(false,TimeZone.SHORT,Locale.US),35,lon);
    }
  }

  /** Solar elevation in degrees. */
  static double elevation(long utcMillis,double lat,double lon){
    Calendar u=Calendar.getInstance(TimeZone.getTimeZone("UTC"));u.setTimeInMillis(utcMillis);
    int doy=u.get(Calendar.DAY_OF_YEAR);double hour=u.get(Calendar.HOUR_OF_DAY)+u.get(Calendar.MINUTE)/60d+u.get(Calendar.SECOND)/3600d;
    double g=2*Math.PI/365*(doy-1+(hour-12)/24);
    double eq=229.18*(0.000075+0.001868*Math.cos(g)-0.032077*Math.sin(g)-0.014615*Math.cos(2*g)-0.040849*Math.sin(2*g));
    double decl=0.006918-0.399912*Math.cos(g)+0.070257*Math.sin(g)-0.006758*Math.cos(2*g)+0.000907*Math.sin(2*g)-0.002697*Math.cos(3*g)+0.00148*Math.sin(3*g);
    double tst=hour*60+eq+4*lon;
    double ha=Math.toRadians(tst/4-180);
    double la=Math.toRadians(lat);
    double cosZ=Math.sin(la)*Math.sin(decl)+Math.cos(la)*Math.cos(decl)*Math.cos(ha);
    return 90-Math.toDegrees(Math.acos(Math.max(-1,Math.min(1,cosZ))));
  }

  /** Solar azimuth in degrees clockwise from true north (same NOAA approximation as {@link #elevation}). */
  static double azimuth(long utcMillis,double lat,double lon){
    Calendar u=Calendar.getInstance(TimeZone.getTimeZone("UTC"));u.setTimeInMillis(utcMillis);
    int doy=u.get(Calendar.DAY_OF_YEAR);double hour=u.get(Calendar.HOUR_OF_DAY)+u.get(Calendar.MINUTE)/60d+u.get(Calendar.SECOND)/3600d;
    double g=2*Math.PI/365*(doy-1+(hour-12)/24);
    double eq=229.18*(0.000075+0.001868*Math.cos(g)-0.032077*Math.sin(g)-0.014615*Math.cos(2*g)-0.040849*Math.sin(2*g));
    double decl=0.006918-0.399912*Math.cos(g)+0.070257*Math.sin(g)-0.006758*Math.cos(2*g)+0.000907*Math.sin(2*g)-0.002697*Math.cos(3*g)+0.00148*Math.sin(3*g);
    double ha=Math.toRadians((hour*60+eq+4*lon)/4-180),la=Math.toRadians(lat);
    double az=Math.toDegrees(Math.atan2(Math.sin(ha),Math.cos(ha)*Math.sin(la)-Math.tan(decl)*Math.cos(la)))+180;
    return (az%360+360)%360;
  }

  // Elevation keyframes → palette. Values chosen as a cinematographer would grade the hour.
  static final float[] E={-18,-8,-4,0,6,20,50};
  static final int[] KEY={0xFF2A1E5C,0xFF1F3C88,0xFF2F5BD3,0xFFFF7A45,0xFFFFB35C,0xFF8FCBFF,0xFFB4E1FF};
  static final int[] FILL_EVENING={0xFF0E2A47,0xFF4A2A6B,0xFF7A3E8E,0xFFC2457A,0xFFFF6F61,0xFFE9BC94,0xFF8FB7E8};
  static final int[] FILL_MORNING={0xFF0E2A47,0xFF3B2F6E,0xFF6A4A9A,0xFFFF8FB1,0xFFFFA48A,0xFFF0CDA8,0xFF8FB7E8};
  static final int[] SHADOW={0xFF0A0814,0xFF0B1430,0xFF10204A,0xFF2B1846,0xFF3A2440,0xFF1C2E44,0xFF1A2A3E};
  static final int[] ACCENT={0xFFB9A4FF,0xFF7AA7FF,0xFF8FB4FF,0xFFFF9A6B,0xFFFFC27A,0xFFA9E3FF,0xFFBDEBFF};
  static final float[] EXPOSURE={0.50f,0.66f,0.82f,0.95f,1.0f,0.86f,0.80f};

  /** Preview only (adb): shifts the light's clock so day and night can be checked at any hour. Not saved. */
  static volatile long shift;

  // The light changes too slowly to see within a minute, so it's worked out once a minute: Home's light, its glass and
  // the wallpaper ask on every light frame, and each answer used to cost two Calendars, a Place and the solar maths.
  // Callers only read a Light, so the same instance is shared. Immutable holders keep it safe from any thread.
  private static final class Memo{final long minute;final String zone;final Light light;Memo(long m,String z,Light l){minute=m;zone=z;light=l;}}
  private static volatile Memo last,here;
  /** The light in the phone's own zone right now; no allocation within a minute. */
  static Light now(){
    long m=Math.floorDiv(System.currentTimeMillis()+shift,60_000L);Memo h=here;
    if(h!=null&&h.minute==m)return h.light;
    Light l=at(System.currentTimeMillis(),TimeZone.getDefault());here=new Memo(m,null,l);return l;
  }
  /** The zone changed: the next {@link #now()} looks it up again instead of waiting for the minute. */
  static void forget(){here=null;last=null;}
  static Light at(long time,TimeZone tz){
    long m=Math.floorDiv(time+shift,60_000L);String zone=tz.getID();Memo c=last;
    if(c!=null&&c.minute==m&&c.zone.equals(zone))return c.light;
    Light l=compute(m*60_000L,tz);last=new Memo(m,zone,l);return l;
  }
  /** {@code time} already includes the preview shift. */
  private static Light compute(long time,TimeZone tz){
    Place p=place(tz);
    double e=elevation(time,p.lat,p.lon);
    // Morning when elevation is rising.
    boolean morning=elevation(time+600_000,p.lat,p.lon)>e;
    Light l=new Light();l.elevation=(float)e;l.morning=morning;
    int i=0;while(i<E.length-2&&e>E[i+1])i++;
    float t=(float)Math.max(0,Math.min(1,(e-E[i])/(E[i+1]-E[i])));
    t=t*t*(3-2*t);
    l.key=mix(KEY[i],KEY[i+1],t);
    int[] fill=morning?FILL_MORNING:FILL_EVENING;l.fill=mix(fill[i],fill[i+1],t);
    l.shadow=mix(SHADOW[i],SHADOW[i+1],t);l.accent=mix(ACCENT[i],ACCENT[i+1],t);
    l.exposure=EXPOSURE[i]+(EXPOSURE[i+1]-EXPOSURE[i])*t;
    l.phase=e<-12?"Night":e<-4?"Blue hour":e<-0.833?(morning?"Dawn":"Dusk"):e<6?(morning?"Sunrise":"Golden hour"):e<12?"Golden hour":"Daylight";
    if(e>=-0.833&&e<1.5)l.phase=morning?"Sunrise":"Sunset";
    return l;
  }

  static int mix(int a,int b,float t){
    return Color.argb(255,
      Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),
      Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),
      Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));
  }

  /** Sun events for the local day containing {@code time}, found by scanning minute by minute. */
  static Day day(long time,TimeZone tz){return day(time,tz,place(tz));}
  static Day day(long time,TimeZone tz,Place p){
    Day d=new Day();d.place=p;
    Calendar c=Calendar.getInstance(tz);c.setTimeInMillis(time);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
    long start=c.getTimeInMillis();double prev=elevation(start,p.lat,p.lon);
    for(int m=1;m<=1440;m++){
      long t=start+m*60_000L;double e=elevation(t,p.lat,p.lon);
      if(prev<-6&&e>=-6&&d.blueMorningStart==0)d.blueMorningStart=t;
      if(prev<-0.833&&e>=-0.833&&d.sunrise==0)d.sunrise=t;
      if(prev<6&&e>=6&&d.goldenMorningEnd==0)d.goldenMorningEnd=t;
      if(prev>6&&e<=6)d.goldenEveningStart=t;
      if(prev>-0.833&&e<=-0.833)d.sunset=t;
      if(prev>-6&&e<=-6)d.blueEveningEnd=t;
      prev=e;
    }
    return d;
  }
}
