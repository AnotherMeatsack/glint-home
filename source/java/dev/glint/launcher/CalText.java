package dev.glint.launcher;

import android.content.Context;
import java.text.SimpleDateFormat;
import java.time.*;
import java.util.*;

/** Calendar's words: dates and times in the phone's locale and 12/24-hour setting, repeat rules and alert names. */
final class CalText {
  private CalText(){}
  static final HashMap<String,SimpleDateFormat> cache=new HashMap<>();
  static String fmt(String skeleton,long ms){
    String key=skeleton+"|"+TimeZone.getDefault().getID()+"|"+Locale.getDefault();
    SimpleDateFormat f=cache.get(key);
    if(f==null){f=new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(),skeleton),Locale.getDefault());cache.put(key,f);}
    return f.format(new Date(ms));
  }
  static String day(String skeleton,int epochDay){return fmt(skeleton,CalStore.dayStart(epochDay));}
  static boolean h24(Context c){return android.text.format.DateFormat.is24HourFormat(c);}
  static String time(Context c,long ms){return fmt(h24(c)?"Hm":"hm",ms);}
  static String time(Context c,int day,int minute){return time(c,CalStore.at(day,Math.min(minute,1439)));}
  /** "9 AM" / "09" style hour labels for the day grid. */
  static String hour(Context c,int h){
    if(h24(c))return String.format(Locale.getDefault(),"%02d:00",h%24);
    int hh=h%12==0?12:h%12;String ampm=(h%24)<12?amPm(0):amPm(1);return hh+" "+ampm;
  }
  static String amPm(int i){String[] s=new java.text.DateFormatSymbols(Locale.getDefault()).getAmPmStrings();return s[Math.max(0,Math.min(s.length-1,i))];}
  static String[] SHORT,LONG;static Locale namesFor;
  static void names(){
    Locale l=Locale.getDefault();if(SHORT!=null&&l.equals(namesFor))return;namesFor=l;SHORT=new String[12];LONG=new String[12];
    for(int i=0;i<12;i++){Month m=Month.of(i+1);
      String s=m.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE,l),f=m.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE,l);
      if(s.matches("\\d+"))s=m.getDisplayName(java.time.format.TextStyle.SHORT,l);if(f.matches("\\d+"))f=m.getDisplayName(java.time.format.TextStyle.FULL,l);
      SHORT[i]=s.endsWith(".")?s.substring(0,s.length()-1):s;LONG[i]=f;}
  }
  static String monthName(int month){names();return LONG[Math.floorMod(month,12)];}
  static String monthShort(int month){names();return SHORT[Math.floorMod(month,12)];}
  static String[] weekdayLetters(){
    String[] out=new String[7];int first=firstWeekday();
    for(int i=0;i<7;i++){DayOfWeek d=DayOfWeek.of(((first-1+i)%7)+1);out[i]=d.getDisplayName(java.time.format.TextStyle.NARROW,Locale.getDefault());}
    return out;
  }
  /** 1 = Monday … 7 = Sunday, from the phone's locale. */
  static int firstWeekday(){
    Locale l=Locale.getDefault();if(!l.equals(fwLocale)){int f=Calendar.getInstance(l).getFirstDayOfWeek();fw=f==Calendar.SUNDAY?7:f-1;fwLocale=l;}
    return fw;
  }
  static int fw=7;static Locale fwLocale;
  /** Column (0..6) of an epoch day in a week starting on the locale's first weekday. */
  static int column(int day){int dow=LocalDate.ofEpochDay(day).getDayOfWeek().getValue();return Math.floorMod(dow-firstWeekday(),7);}
  static int weekStart(int day){return day-column(day);}
  static boolean weekend(int day){DayOfWeek d=LocalDate.ofEpochDay(day).getDayOfWeek();return d==DayOfWeek.SATURDAY||d==DayOfWeek.SUNDAY;}

  /** Event time line for detail pages and lists. */
  static String when(Context c,CalStore.Ev e){
    if(e.allDay){
      if(e.endDay==e.startDay)return day("EEEEMMMMdyyyy",e.startDay);
      return day("EEEMMMd",e.startDay)+" – "+day("EEEMMMdyyyy",e.endDay);
    }
    return day("EEEEMMMMdyyyy",e.startDay);
  }
  static String hours(Context c,CalStore.Ev e){
    if(e.allDay)return "all-day";
    if(e.startDay==e.endDay)return "from "+time(c,e.begin)+" to "+time(c,e.end);
    return "from "+time(c,e.begin)+" to "+day("EEEMMMd",e.endDay)+", "+time(c,e.end);
  }

  // ---------------------------------------------------------------------------------------------------------------
  static final String[] REPEAT_LABELS={"Never","Every Day","Every Week","Every 2 Weeks","Every Month","Every Year"};
  static final String[] REPEAT_RULES={null,"FREQ=DAILY","FREQ=WEEKLY","FREQ=WEEKLY;INTERVAL=2","FREQ=MONTHLY","FREQ=YEARLY"};
  /** Which preset a rule is, or -1 for a custom rule. */
  static int preset(String rule){
    if(rule==null||rule.isEmpty())return 0;
    String freq="";int interval=1;int other=0;int byday=0;
    for(String part:rule.toUpperCase(Locale.ROOT).split(";")){
      if(part.startsWith("FREQ="))freq=part.substring(5);
      else if(part.startsWith("INTERVAL="))try{interval=Integer.parseInt(part.substring(9));}catch(Exception e){other++;}
      else if(part.startsWith("BYDAY="))byday=part.substring(6).split(",").length;
      else if(part.startsWith("WKST=")||part.startsWith("UNTIL=")||part.startsWith("COUNT=")||part.isEmpty()){}
      else if(part.startsWith("BYMONTHDAY=")||part.startsWith("BYMONTH=")){if(part.contains(","))other++;}
      else other++;
    }
    if(other>0)return -1;
    switch(freq){
      case "DAILY":return interval==1&&byday==0?1:-1;
      case "WEEKLY":return byday<=1?(interval==1?2:interval==2?3:-1):-1;
      case "MONTHLY":return interval==1&&byday==0?4:-1;
      case "YEARLY":return interval==1&&byday==0?5:-1;
      default:return -1;
    }
  }
  static String repeatLabel(String rule){int p=preset(rule);return p<0?"Custom":REPEAT_LABELS[p];}
  static String repeatSentence(String rule){
    int p=preset(rule);if(p==0)return null;
    String base=p<0?"Repeats on a custom schedule":p==1?"Repeats every day":p==2?"Repeats every week":p==3?"Repeats every 2 weeks":p==4?"Repeats every month":"Repeats every year";
    String until=null;
    for(String part:rule.toUpperCase(Locale.ROOT).split(";")){
      if(part.startsWith("UNTIL=")){String u=part.substring(6);try{int y=Integer.parseInt(u.substring(0,4)),m=Integer.parseInt(u.substring(4,6)),d=Integer.parseInt(u.substring(6,8));until=day("MMMdyyyy",(int)LocalDate.of(y,m,d).toEpochDay());}catch(Exception ignored){}}
      if(part.startsWith("COUNT="))until=part.substring(6)+" times";
    }
    return until==null?base:until.endsWith("times")?base+", "+until:base+" until "+until;
  }

  static final int[] ALERTS_TIMED={-1000,0,5,10,15,30,60,120,1440,2880,10080};
  static final int[] ALERTS_ALLDAY={-1000,-540,900,2340,9540};
  static String alertLabel(int m,boolean allDay){
    if(m==-1000)return "None";
    if(allDay){if(m==-540)return "On day of event (9 AM)";if(m==900)return "1 day before (9 AM)";if(m==2340)return "2 days before (9 AM)";if(m==9540)return "1 week before";}
    if(m==0)return "At time of event";if(m<0)return (-m)+" minutes after";
    if(m%10080==0)return m/10080==1?"1 week before":m/10080+" weeks before";
    if(m%1440==0)return m/1440==1?"1 day before":m/1440+" days before";
    if(m%60==0)return m/60==1?"1 hour before":m/60+" hours before";
    return m+" minutes before";
  }
}
