package dev.glint.launcher;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;

/** Run only on a disposable emulator: exercises the real settings and dock controls. */
public final class DockIconCheck extends Instrumentation {
  Bundle args;HomeActivity home;int checks;
  public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
  void require(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
  View text(View v,String label){if(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))return v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View hit=text(((ViewGroup)v).getChildAt(i),label);if(hit!=null)return hit;}return null;}
  View described(View v,String label){if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View hit=described(((ViewGroup)v).getChildAt(i),label);if(hit!=null)return hit;}return null;}
  void tap(String label){View v=text(home.overlays,label);require(v!=null,"Missing control: "+label);while(v!=null&&!v.hasOnClickListeners())v=(v.getParent() instanceof View)?(View)v.getParent():null;require(v!=null&&v.performClick(),"Unclickable: "+label);}
  void main(Runnable r){runOnMainSync(r);waitForIdleSync();}
  @Override public void onStart(){Bundle result=new Bundle();try{
    home=(HomeActivity)startActivitySync(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
    for(int i=0;i<100&&home.apps.isEmpty();i++)Thread.sleep(100);
    main(()->{
      if("restart".equals(args.getString("phase"))){
        require(home.dockApps().equals(Arrays.asList("com.android.settings")),"Dock did not survive process restart");
        require("dev.glint.testpack".equals(IconPacks.selected(home)),"Pack did not survive restart");
        require(home.icon("com.android.settings",64).getPixel(32,32)==Color.MAGENTA,"Pack did not render after restart");return;
      }
      home.closeAll(false);home.saveDock(Arrays.asList("com.android.settings","@safari"));
      home.openSettings();tap("Dock apps");home.closeAll(false);home.openDock();
      View arrow=described(home.overlays,"Move "+home.label("com.android.settings")+" right");require(arrow!=null&&arrow.performClick(),"Reorder control missing");require(home.dockApps().equals(Arrays.asList("@safari","com.android.settings")),"Reorder not saved");
      home.closeAll(false);home.dockAppOptions("@safari");tap("Remove from Dock");require(home.dockApps().equals(Arrays.asList("com.android.settings")),"Remove failed");
      home.closeAll(false);home.openDock();tap("Add app");tap(home.label("@safari"));require(home.dockApps().size()==2&&home.dockApps().get(1).equals("@safari"),"Add failed");
      home.closeAll(false);home.chooseDockApp("@safari");String replacement=null;for(Host.App app:home.apps)if(!app.pkg.equals("@safari")&&!app.pkg.equals("com.android.settings")){replacement=app.pkg;tap(app.name);break;}require(replacement!=null&&home.dockApps().get(1).equals(replacement),"Replacement failed");
      home.closeAll(false);home.saveDock(Collections.emptyList());require(home.dockApps().isEmpty()&&home.dock.getChildCount()==0,"Empty dock restored defaults");
      require(home.homeHistory.undo(),"Dock undo failed");home.reloadArrangement();require(home.dockApps().size()==2,"Undo did not restore dock");
      home.closeAll(false);home.saveDock(Arrays.asList("com.android.settings"));
      home.dock.getChildAt(0).performLongClick();require(text(home.overlays,"Change Dock App")!=null,"Dock long-press missing replace");require(text(home.overlays,"Change Icon")!=null,"Dock missing icon action");
      home.closeAll(false);require(IconPacks.installed(home).size()>=1,"Pack discovery failed");
      require("com.android.settings/com.android.settings.Settings".equals(IconPacks.normalize("ComponentInfo{com.android.settings/.Settings}")),"Relative component normalization failed");
      require(IconPacks.normalize("garbage")==null,"Malformed component accepted");
      IconPacks.Data parsed=new IconPacks.Data("test",home.getResources());
      try{org.xmlpull.v1.XmlPullParser parser=android.util.Xml.newPullParser();parser.setInput(new StringReader("<resources><calendar component='ComponentInfo{com.android.settings/.Settings}' prefix='day_'/><item component='broken' drawable='no'/></resources>"));IconPacks.parse(parser,parsed);}catch(Exception e){throw new RuntimeException(e);}
      require(parsed.components.size()==1&&parsed.components.values().iterator().next().calendar,"Calendar or malformed mapping parsing failed");
      require(!IconPacks.select(home,"missing.package"),"Missing pack accepted");
      require(IconPacks.select(home,"dev.glint.testpack"),"Fixture pack failed to apply");Squircle.clear();home.refreshIcons();
      require(home.icon("com.android.settings",64).getPixel(32,32)==Color.MAGENTA,"Pack drawable not rendered");
      require(IconPacks.icon(home,"@safari")==null&&IconPacks.icon(home,"not.installed")==null,"Fallback failed");
      String key=Squircle.key(home,"com.android.settings",64);IconPacks.select(home,"");require(!key.equals(Squircle.key(home,"com.android.settings",64)),"Pack cache key did not change");require(home.icon("com.android.settings",64).getPixel(32,32)!=Color.MAGENTA,"Pack cache stuck after reset");
      IconPacks.select(home,"dev.glint.testpack");Squircle.clear();
      try{Bitmap own=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);own.eraseColor(Color.CYAN);File file=Folders.iconFile(home,"com.android.settings");file.getParentFile().mkdirs();try(FileOutputStream out=new FileOutputStream(file)){own.compress(Bitmap.CompressFormat.PNG,100,out);}require(home.icon("com.android.settings",64).getPixel(32,32)==Color.CYAN,"Photo icon lost priority");}catch(Exception e){throw new RuntimeException(e);}finally{Folders.resetIcon(home,"com.android.settings");Squircle.clear();}
      home.closeAll(false);home.openSettings();tap("Icon pack");require(text(home.overlays,"Glint icons")!=null,"Pack picker missing default");
      home.closeAll(false);home.refreshIcons();
    });
    result.putString("result","passed");result.putInt("checks",checks);
  }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}finish(result.containsKey("error")?0:-1,result);}
}
