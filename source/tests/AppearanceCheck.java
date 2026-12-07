package dev.glint.launcher;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Layout & motion: each choice changes Home at once, Cancel returns every preference exactly, Done keeps them, and
 * the edit bar's Undo restores an arrangement. Disposable emulators only. Screenshots go to the app's files folder.
 */
public final class AppearanceCheck extends Instrumentation {
  volatile HomeActivity home;int checks;final StringBuilder log=new StringBuilder();
  @Override public void onCreate(Bundle b){super.onCreate(b);start();}
  @Override public void callActivityOnResume(Activity a){super.callActivityOnResume(a);if(a instanceof HomeActivity)home=(HomeActivity)a;}
  void require(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
  void main(Runnable r){AtomicReference<Throwable> e=new AtomicReference<>();runOnMainSync(()->{try{r.run();}catch(Throwable t){e.set(t);}});if(e.get()!=null)throw new RuntimeException(e.get());}
  void shot(String name)throws Exception{
    Thread.sleep(700);Bitmap b=getUiAutomation().takeScreenshot();if(b==null)return;
    File dir=getTargetContext().getExternalFilesDir("checks");dir.mkdirs();
    try(FileOutputStream o=new FileOutputStream(new File(dir,name+".png"))){b.compress(Bitmap.CompressFormat.PNG,100,o);}
  }
  Map<String,?> appearance(){return new TreeMap<>(getTargetContext().getSharedPreferences("appearance",0).getAll());}
  /** Taps the option labelled {@code text} inside the open sheet (by finding it, not by screen position). */
  void choose(String text){
    main(()->{
      Overlay.Sheet s=null;for(Overlay o:home.open)if(o instanceof Overlay.Sheet)s=(Overlay.Sheet)o;
      require(s!=null,"No sheet open");
      ArrayList<View> found=new ArrayList<>();s.panel.findViewsWithText(found,text,View.FIND_VIEWS_WITH_TEXT);
      require(!found.isEmpty(),"No option "+text);found.get(0).performClick();
    });
  }
  @Override public void onStart(){
    Bundle out=new Bundle();
    try{
      if(!"ranchu".equals(Build.HARDWARE)&&!"goldfish".equals(Build.HARDWARE)&&!Build.MODEL.contains("sdk"))throw new IllegalStateException("Disposable emulator required");
      getTargetContext().startActivity(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      for(int i=0;i<80&&(home==null||!home.resumed);i++)Thread.sleep(100);
      main(()->{home.closeAll(false);home.setEditing(false);home.pager.go(0,false);});Thread.sleep(500);
      Map<String,?> before=appearance();int rowsBefore=getTargetContext().getSharedPreferences("studio",0).getInt(HomeActivity.GRID_ROWS,0);
      int[] icon={0};main(()->icon[0]=home.grid.iconPx);
      shot("1-home");
      main(()->home.openAppearance());Thread.sleep(900);shot("2-sheet");
      // Whatever size is set now, pick another and see it apply live.
      int startSize=getTargetContext().getSharedPreferences("appearance",0).getInt("icon_size",1);
      boolean grow=startSize<2;choose(grow?"Large":"Small");Thread.sleep(500);
      int[] large={0};main(()->large[0]=home.grid.iconPx);
      require(grow?large[0]>icon[0]:large[0]<icon[0],"Icon size did not apply live ("+icon[0]+" -> "+large[0]+")");shot("3-size");
      main(()->{Overlay.Sheet s=null;for(Overlay o:home.open)if(o instanceof Overlay.Sheet)s=(Overlay.Sheet)o;
        ArrayList<View> f=new ArrayList<>();s.content.findViewsWithText(f,"Names under icons",View.FIND_VIEWS_WITH_TEXT);((View)f.get(0).getParent()).performClick();});
      Thread.sleep(500);
      boolean[] labels={true};main(()->labels[0]=home.grid.labels);require(!labels[0],"Hiding names did not apply live");shot("4-no-names");
      choose("Instant");Thread.sleep(200);
      require("none".equals(getTargetContext().getSharedPreferences("appearance",0).getString("launch_style","")),"Instant did not apply");
      choose("Cancel");Thread.sleep(800);
      require(appearance().equals(before),"Cancel did not restore preferences exactly: "+before+" vs "+appearance());
      require(getTargetContext().getSharedPreferences("studio",0).getInt(HomeActivity.GRID_ROWS,0)==rowsBefore,"Cancel changed rows");
      int[] back={0};main(()->back[0]=home.grid.iconPx);require(back[0]==icon[0],"Cancel left icons resized");
      main(()->require(home.grid.labels,"Cancel left names hidden"));
      shot("5-after-cancel");
      // Changing Motion keeps the sheet (and Cancel's starting point): Cancel after Reduced + Large puts both back.
      main(()->home.openAppearance());Thread.sleep(900);
      choose("Large");Thread.sleep(300);choose("Reduced");Thread.sleep(400);
      require(getTargetContext().getSharedPreferences("appearance",0).getBoolean("reduce_motion",false),"Reduced did not apply");
      main(()->{int sheets=0;for(Overlay o:home.open)if(o instanceof Overlay.Sheet)sheets++;require(sheets==1,"Changing Motion closed or duplicated the sheet");});
      main(()->{Overlay.Sheet s=null;for(Overlay o:home.open)if(o instanceof Overlay.Sheet)s=(Overlay.Sheet)o;
        ArrayList<View> f=new ArrayList<>();s.content.findViewsWithText(f,"Instant",View.FIND_VIEWS_WITH_TEXT);
        require(!f.isEmpty()&&!f.get(0).isEnabled(),"Apps open stays enabled under Reduce Motion");
        require(String.valueOf(f.get(0).getContentDescription()).contains("unavailable"),"TalkBack is not told Apps open is unavailable");});
      shot("6-reduced");
      choose("Cancel");Thread.sleep(800);
      require(appearance().equals(before),"Cancel after a Motion change did not restore exactly: "+before+" vs "+appearance());
      // Dismissing any other way (Back, a tap on Home, a drag down) also puts everything back.
      main(()->home.openAppearance());Thread.sleep(900);choose("Large");Thread.sleep(300);
      main(()->{for(Overlay o:new ArrayList<>(home.open))if(o instanceof Overlay.Sheet)o.back();});Thread.sleep(800);
      require(appearance().equals(before),"Back kept a previewed change: "+appearance());
      int[] again={0};main(()->again[0]=home.grid.iconPx);require(again[0]==icon[0],"Back left icons resized");
      // Icon style previews live and Cancel puts it back; a sheet opened for one setting lands on it.
      main(()->home.openAppearance());Thread.sleep(900);choose("Dark");Thread.sleep(600);
      require("dark".equals(getTargetContext().getSharedPreferences("appearance",0).getString("icon_style","")),"Dark icons did not apply");
      shot("8-dark-icons");
      choose("Cancel");Thread.sleep(800);
      require(appearance().equals(before),"Cancel did not restore the icon style: "+appearance());
      main(()->home.openSetting("reduce_motion"));Thread.sleep(1200);
      main(()->{Overlay.Sheet s=null;for(Overlay o:home.open)if(o instanceof Overlay.Sheet)s=(Overlay.Sheet)o;
        require(s!=null,"Search's Reduce Motion did not open Layout & motion");
        ArrayList<View> f=new ArrayList<>();s.content.findViewsWithText(f,"Reduced",View.FIND_VIEWS_WITH_TEXT);
        int[] cell=new int[2],box=new int[2];f.get(0).getLocationOnScreen(cell);s.scroll.getLocationOnScreen(box);
        require(cell[1]>=box[1]&&cell[1]<box[1]+s.scroll.getHeight(),"Reduce Motion is off screen when opened from Search");});
      shot("9-search-lands-on-motion");
      choose("Cancel");Thread.sleep(700);
      // Done keeps a change; then put it back by hand.
      main(()->home.openAppearance());Thread.sleep(900);choose(startSize==0?"Standard":"Small");Thread.sleep(300);choose("Done");Thread.sleep(800);
      require(getTargetContext().getSharedPreferences("appearance",0).getInt("icon_size",1)==(startSize==0?1:0),"Done did not keep the choice");
      main(()->{home.getSharedPreferences("appearance",0).edit().putInt("icon_size",startSize).commit();home.relayoutHome();});
      // Rows below what's in use are offered as unavailable, never applied.
      main(()->home.openAppearance());Thread.sleep(900);
      int inUse=home.rowsInUse();
      if(inUse>4){choose("4");Thread.sleep(300);require(getTargetContext().getSharedPreferences("studio",0).getInt(HomeActivity.GRID_ROWS,0)==rowsBefore,"Rows below those in use were applied");}
      choose("Cancel");Thread.sleep(600);
      // Undo in the edit bar restores the arrangement exactly, without leaving edit mode.
      SharedPreferences sp=getTargetContext().getSharedPreferences("studio",0);
      String pages=sp.getString("home_pages_more_v1","");
      main(()->home.setEditing(true));Thread.sleep(400);
      main(()->{home.homeHistory.flush();sp.edit().putString("home_pages_more_v1","[[{\"name\":\"Settings\",\"package\":\"com.android.settings\"}],[{\"name\":\"Clock\",\"package\":\"@clock\"}]]").commit();home.homeHistory.flush();home.reloadArrangement(true);home.updateHistoryButtons();});
      Thread.sleep(500);
      main(()->{require(home.undoButton.isEnabled(),"Undo is not offered after a change");home.undoButton.performClick();});Thread.sleep(600);
      require(pages.equals(sp.getString("home_pages_more_v1","")),"Undo did not restore the pages");
      main(()->{require(home.editingHome,"Undo left edit mode");require(home.redoButton.getVisibility()==View.VISIBLE,"Redo is not offered after Undo");});
      Thread.sleep(300);
      main(()->{TextView d=home.editDone;int natural=Math.round(d.getPaint().measureText("Done"))+d.getPaddingLeft()+d.getPaddingRight();
        require(d.getWidth()>=natural&&d.getLineCount()==1,"Done is squeezed ("+d.getWidth()+" < "+natural+")");
        int[] at=new int[2];d.getLocationOnScreen(at);require(at[0]+d.getWidth()<=home.root.getWidth(),"Done runs off the screen");});
      shot("7-edit-bar-redo");
      main(()->home.setEditing(false));
      out.putString("result","passed");out.putInt("checks",checks);
    }catch(Throwable t){out.putString("error",android.util.Log.getStackTraceString(t));}
    finish(out.containsKey("error")?0:-1,out);
  }
}
