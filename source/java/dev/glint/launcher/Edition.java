package dev.glint.launcher;

import android.content.*;
import android.content.pm.*;
import android.provider.MediaStore;
import java.util.*;

/** Initial choices come from Android's installed apps and intent handlers. */
final class Edition {
  private Edition(){}
  static final boolean PERSONAL=false;

  /** The first Home page on a fresh public install: the phone's own default apps for everyday things. */
  static ArrayList<HomePins.Pin> defaultPins(Context c){
    LinkedHashMap<String,String> out=new LinkedHashMap<>();
    PackageManager pm=c.getPackageManager();
    addCategory(out,pm,Intent.CATEGORY_APP_GALLERY,"com.sec.android.gallery3d","com.google.android.apps.photos");
    addCategory(out,pm,Intent.CATEGORY_APP_CALENDAR,"com.samsung.android.calendar","com.google.android.calendar");
    addCategory(out,pm,Intent.CATEGORY_APP_MAPS,"com.google.android.apps.maps");
    addCategory(out,pm,Intent.CATEGORY_APP_MUSIC);
    addCategory(out,pm,Intent.CATEGORY_APP_EMAIL,"com.google.android.gm");
    addCategory(out,pm,Intent.CATEGORY_APP_CONTACTS,"com.samsung.android.app.contacts","com.google.android.contacts");
    addCategory(out,pm,Intent.CATEGORY_APP_FILES,"com.sec.android.app.myfiles","com.google.android.apps.nbu.files");
    addCategory(out,pm,Intent.CATEGORY_APP_CALCULATOR,"com.sec.android.app.popupcalculator","com.google.android.calculator");
    addCategory(out,pm,Intent.CATEGORY_APP_MARKET,"com.android.vending");
    addFirstInstalled(out,pm,"com.sec.android.app.clockpackage","com.google.android.deskclock","com.android.deskclock");
    addFirstInstalled(out,pm,"com.samsung.android.app.notes","com.google.android.keep");
    addFirstInstalled(out,pm,"com.android.settings");
    ArrayList<HomePins.Pin> pins=new ArrayList<>();
    for(Map.Entry<String,String> e:out.entrySet())pins.add(new HomePins.Pin(e.getValue(),e.getKey()));
    return pins;
  }

  /** Use the phone's chosen handler first. Some Galaxy apps have no CATEGORY_APP_* activity. */
  static ArrayList<String> defaultDock(Context c){
    PackageManager pm=c.getPackageManager();
    LinkedHashMap<String,String> out=new LinkedHashMap<>();
    addResolved(out,pm,new Intent(Intent.ACTION_DIAL),"com.samsung.android.dialer","com.google.android.dialer","com.android.dialer");
    addResolved(out,pm,new Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("smsto:")),"com.google.android.apps.messaging","com.samsung.android.messaging","com.android.messaging");
    String browser=browserPackage(c);
    if(browser!=null)out.put(browser,browser.equals("@safari")?"Glint Browser":label(pm,browser));
    addResolved(out,pm,new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),"com.sec.android.app.camera","com.google.android.GoogleCamera","com.android.camera2");
    return new ArrayList<>(out.keySet());
  }

  static String handler(Context c,Intent intent,String... fallback){
    LinkedHashMap<String,String> candidates=new LinkedHashMap<>();
    addResolved(candidates,c.getPackageManager(),intent,fallback);
    return candidates.isEmpty()?null:candidates.keySet().iterator().next();
  }

  static String browserPackage(Context c){
    String pkg=handler(c,new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://example.org/")),"com.sec.android.app.sbrowser","com.android.chrome","com.android.browser");
    if(pkg==null)return null;
    return pkg.equals(c.getPackageName())?"@safari":pkg;
  }

  enum SearchAlias {
    SAFARI("Safari","Web browser"), APP_STORE("App Store","App store"), PHOTOS("Photos","Photo library");

    final String word,kind,term;
    SearchAlias(String word,String kind){this.word=word;this.kind=kind;term=word.toLowerCase(Locale.US);}

    static SearchAlias forQuery(String query){
      for(SearchAlias alias:values())if(alias.score(query)>0)return alias;
      return null;
    }

    int score(String query){
      if(query.equals(term))return 260;
      return query.length()>=3&&term.startsWith(query)?160:0;
    }

    static final class Destination {
      final String pkg,explanation;
      Destination(String pkg,String explanation){this.pkg=pkg;this.explanation=explanation;}
    }

    /** Every alias's destination for one apps list. PackageManager calls: SearchIndex runs this off the main thread. */
    static EnumMap<SearchAlias,Destination> resolveAll(Context context,Set<String> available){
      EnumMap<SearchAlias,Destination> out=new EnumMap<>(SearchAlias.class);
      for(SearchAlias alias:values()){
        try{Destination d=alias.destination(context,available);if(d!=null)out.put(alias,d);}
        catch(RuntimeException unavailable){}   // a package changing mid-lookup: that alias just doesn't show this time
      }
      return out;
    }

    Destination destination(Context context,Set<String> available){
      if(this==SAFARI){
        Intent web=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://example.org/")).addCategory(Intent.CATEGORY_BROWSABLE);
        String selected=resolved(context,available,web,"@safari");
        if(selected!=null)return describe(selected,"Your default browser");
        String fallback=firstAvailable(available,"com.sec.android.app.sbrowser","com.android.chrome","com.android.browser");
        if(fallback!=null)return describe(fallback,kind);
        // The system chooser is not a launchable result. If no browser is selected, find an installed handler.
        for(ResolveInfo candidate:context.getPackageManager().queryIntentActivities(web,PackageManager.MATCH_DEFAULT_ONLY)){
          if(candidate.activityInfo!=null&&available.contains(candidate.activityInfo.packageName))return describe(candidate.activityInfo.packageName,kind);
        }
        return describe(firstAvailable(available,"@safari"),kind);
      }
      boolean gallery=this==PHOTOS;
      Intent category=Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,gallery?Intent.CATEGORY_APP_GALLERY:Intent.CATEGORY_APP_MARKET);
      String selected=resolved(context,available,category,null);
      if(selected!=null)return describe(selected,kind);
      String fallback=gallery?firstAvailable(available,"com.sec.android.gallery3d","com.google.android.apps.photos","@photos")
          :firstAvailable(available,"com.android.vending","com.sec.android.app.samsungapps");
      return describe(fallback,kind);
    }

    private Destination describe(String pkg,String reason){
      return pkg==null?null:new Destination(pkg,reason+" · Matches “"+word+"”");
    }

    private static String firstAvailable(Set<String> available,String... candidates){
      for(String pkg:candidates)if(available.contains(pkg))return pkg;
      return null;
    }

    private static String resolved(Context context,Set<String> available,Intent intent,String ownTool){
      ResolveInfo match=context.getPackageManager().resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
      if(match==null||match.activityInfo==null)return null;
      String pkg=match.activityInfo.packageName;
      if("android".equals(pkg))return null;
      if(pkg.equals(context.getPackageName()))pkg=ownTool;
      return pkg!=null&&available.contains(pkg)?pkg:null;
    }
  }

  private static void addCategory(Map<String,String> out,PackageManager pm,String category,String... fallback){
    addResolved(out,pm,Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,category),fallback);
  }

  private static void addResolved(Map<String,String> out,PackageManager pm,Intent intent,String... fallback){
    ResolveInfo r=pm.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
    if(r!=null&&r.activityInfo!=null){
      String pkg=r.activityInfo.packageName;
      if(!"android".equals(pkg)&&addFirstInstalled(out,pm,pkg))return;
    }
    addFirstInstalled(out,pm,fallback);
  }

  private static boolean addFirstInstalled(Map<String,String> out,PackageManager pm,String... candidates){
    for(String pkg:candidates){
      if(pm.getLaunchIntentForPackage(pkg)!=null){out.put(pkg,label(pm,pkg));return true;}
    }
    return false;
  }

  static String label(PackageManager pm,String pkg){try{return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();}catch(Exception e){return pkg;}}
}
