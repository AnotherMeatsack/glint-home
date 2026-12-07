package dev.glint.launcher;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.graphics.Rect;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Glint 1.5 adaptive layout: resizing, spreads, folds and recreation must never change the saved arrangement and must
 * keep your place. Disposable emulators only: it resizes the display and sets a forced fold, then restores both.
 */
public final class AdaptiveCheck extends Instrumentation {
  volatile HomeActivity home;int checks;final StringBuilder log=new StringBuilder();boolean seeded;String seededFrom;
  static final String[] LAYOUT={"home_apps_v1","home_pages_more_v1","dock_apps_v1","folders_v1",HomePages.HIDDEN,HomePages.STACK,HomeActivity.GRID_ROWS,"home_stack_rows"};

  @Override public void onCreate(Bundle b){super.onCreate(b);start();}
  @Override public void callActivityOnResume(Activity a){super.callActivityOnResume(a);if(a instanceof HomeActivity)home=(HomeActivity)a;}
  void require(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
  void note(String s){log.append(s).append('\n');android.util.Log.i("GlintAdaptive",s);}
  void main(Runnable r){AtomicReference<Throwable> e=new AtomicReference<>();runOnMainSync(()->{try{r.run();}catch(Throwable t){e.set(t);}});if(e.get()!=null)throw new RuntimeException(e.get());}
  String shell(String cmd)throws Exception{
    ParcelFileDescriptor fd=getUiAutomation().executeShellCommand(cmd);StringBuilder out=new StringBuilder();
    try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd)){byte[] buf=new byte[4096];int n;while((n=in.read(buf))>0)out.append(new String(buf,0,n));}
    return out.toString().trim();
  }
  void home()throws Exception{
    getTargetContext().startActivity(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    for(int i=0;i<80;i++){if(home!=null&&home.resumed&&home.hasWindowFocus())return;Thread.sleep(100);}
    throw new AssertionError("Home did not come to the front");
  }
  /** Waits until Home has laid out at the window's current size. */
  void settle(String what)throws Exception{
    for(int i=0;i<60;i++){
      boolean[] ok={false};
      main(()->{Rect r=home.getWindowManager().getCurrentWindowMetrics().getBounds();ok[0]=home.root.getWidth()==r.width()&&home.root.getHeight()==r.height()&&!home.root.isLayoutRequested()&&home.pager.getWidth()>0&&home.pitch>0;});
      if(ok[0]){Thread.sleep(250);return;}
      Thread.sleep(100);
    }
    throw new AssertionError("Home never relaid out for "+what);
  }
  Map<String,String> layout(){
    SharedPreferences p=getTargetContext().getSharedPreferences("studio",0);Map<String,String> out=new TreeMap<>();
    for(String k:LAYOUT){Object v=p.getAll().get(k);out.put(k,v==null?null:String.valueOf(v));}
    return out;
  }
  int visibleItems(){int[] n={0};main(()->{for(AppGrid g:home.grids)for(int i=0;i<g.tiles.size();i++)if(!g.items.get(i).empty()&&i<g.capacity())n[0]++;});return n[0];}
  int totalItems(){int[] n={0};main(()->{for(AppGrid g:home.grids)for(AppGrid.Item it:g.items)if(!it.empty())n[0]++;});return n[0];}

  @Override public void onStart(){
    Bundle out=new Bundle();
    try{
      if(!"ranchu".equals(Build.HARDWARE)&&!"goldfish".equals(Build.HARDWARE)&&!Build.MODEL.contains("sdk"))throw new IllegalStateException("Disposable emulator required");
      shell("wm size reset");shell("settings delete global display_features");
      home();settle("start");
      main(()->{home.closeAll(false);home.setEditing(false);home.pager.go(0,false);});
      SharedPreferences sp=getTargetContext().getSharedPreferences("studio",0);
      if(home.grids.size()<2){
        // A second page with a deliberate gap, so continuity and gap preservation are both exercised.
        seededFrom=sp.getString("home_pages_more_v1","");seeded=true;
        sp.edit().putString("home_pages_more_v1","[[{\"name\":\"Settings\",\"package\":\"com.android.settings\"},{\"name\":\"\",\"package\":\"\"},{\"name\":\"Clock\",\"package\":\"@clock\"}]]").commit();
        main(()->home.loadPages());Thread.sleep(300);
      }
      Map<String,String> before=layout();int items=totalItems();
      require(before.get(HomeActivity.GRID_ROWS)!=null,"Rows were not decided on a whole-screen phone layout");
      note("phone rows="+before.get(HomeActivity.GRID_ROWS)+" items="+items+" pages="+home.grids.size());
      HomeActivity first=home;
      require(visibleItems()==items,"Some icons are hidden on the phone layout");

      // Page continuity: remember the second page as the one you touched.
      boolean twoPages=home.grids.size()>1;
      if(twoPages)main(()->{home.pager.go(1,false);home.touchedPage=1;});

      String[][] shapes={{"1600x2560","tablet portrait"},{"2560x1600","tablet landscape"},{"2340x1080","short and wide"},{"1840x2208","unfolded"},{"1080x2340","phone again"}};
      for(String[] shape:shapes){
        shell("wm size "+shape[0]);settle(shape[1]);
        require(home==first,"Home was recreated by a resize ("+shape[1]+")");
        Map<String,String> now=layout();
        require(now.equals(before),"Saved layout changed after "+shape[1]+": "+diff(before,now));
        require(totalItems()==items,"Icons were added or lost after "+shape[1]);
        require(visibleItems()==items,"Icons are hidden after "+shape[1]);
        int[] span={0},page={0},dock={0};float[] icon={0};boolean[] shows={false};
        main(()->{span[0]=home.pager.span;page[0]=home.pager.page;shows[0]=home.pager.shows(1);icon[0]=home.grid.iconPx/home.getResources().getDisplayMetrics().density;dock[0]=home.dock.getWidth();});
        float wDp=home.root.getWidth()/home.getResources().getDisplayMetrics().density;
        note(shape[1]+": "+shape[0]+" width="+Math.round(wDp)+"dp span="+span[0]+" page="+page[0]+" icon="+Math.round(icon[0])+"dp dock="+dock[0]+"px");
        // A spread needs a wide window whose two pages each get at least a phone's width.
        boolean two=wDp>=600&&(wDp-2*12-28)/2f>=HomeActivity.MIN_SPREAD_PAGE_DP;
        require(span[0]==(two?2:1),"Spread does not match window width at "+shape[1]+" (span "+span[0]+")");
        if(twoPages)require(span[0]==2?page[0]==0&&shows[0]:page[0]==1,"Lost your page at "+shape[1]);
      }

      // Search text and an open panel survive a resize without recreation.
      main(()->{home.pager.go(0,false);home.openSearch(false);home.search.field.setText("set");});Thread.sleep(500);
      shell("wm size 2560x1600");settle("search in landscape");
      main(()->{require(home==first,"Recreated with search open");require(home.search!=null&&home.search.isAttachedToWindow()&&"set".contentEquals(home.search.field.getText()),"Search text lost on resize");});
      shell("wm size reset");settle("reset");

      // A recreation (what a display-size change does) brings back the page, search text and edit state.
      if(twoPages)main(()->{home.closeAll(false);home.pager.go(1,false);home.touchedPage=1;});
      main(()->{home.openSearch(false);home.search.field.setText("clock");});Thread.sleep(400);
      home=null;main(()->first.recreate());
      for(int i=0;i<80&&(home==null||home==first||!home.resumed);i++)Thread.sleep(100);
      require(home!=null&&home!=first,"Recreation did not produce a new Home");settle("recreated");Thread.sleep(600);
      main(()->{
        require(home.search!=null&&home.search.isAttachedToWindow()&&"clock".contentEquals(home.search.field.getText()),"Search was not restored after recreation");
        if(twoPages)require(home.pager.page==1,"Page was not restored after recreation (page "+home.pager.page+")");
      });
      require(layout().equals(before),"Recreation changed the saved layout");
      main(()->home.closeAll(false));

      // A forced vertical fold on a wide window: the spread's gutter must contain it.
      shell("wm size 2208x1840");settle("fold-sized");
      int foldX=1104;
      shell("settings put global display_features fold-["+foldX+",0,"+foldX+",1840]-half-opened");Thread.sleep(1500);
      boolean[] gotFold={false};float[] slots=new float[4];
      main(()->{gotFold[0]=home.fold!=null;if(home.pager.span>1){int[] at=new int[2];home.pager.getLocationInWindow(at);slots[0]=at[0]+home.pager.slotLeft+home.pager.slotWidth;slots[1]=at[0]+home.pager.slotLeft+home.pager.step;}});
      note("fold reported="+gotFold[0]+" extensions="+home.posture.available+" level="+home.posture.level+(gotFold[0]?" fold="+home.fold:"")+" leftSlotEnd="+slots[0]+" rightSlotStart="+slots[1]);
      if(gotFold[0]){
        require(slots[0]<=foldX&&slots[1]>=foldX,"The fold crosses a page: left page ends "+slots[0]+", right begins "+slots[1]);
        require(layout().equals(before),"Fold changed the saved layout");
      }
      out.putBoolean("fold_reported",gotFold[0]);
      out.putString("result","passed");out.putInt("checks",checks);
    }catch(Throwable t){out.putString("error",android.util.Log.getStackTraceString(t));}
    finally{
      try{shell("settings delete global display_features");shell("wm size reset");}catch(Exception ignored){}
      if(seeded){SharedPreferences sp=getTargetContext().getSharedPreferences("studio",0);if(seededFrom.isEmpty())sp.edit().remove("home_pages_more_v1").commit();else sp.edit().putString("home_pages_more_v1",seededFrom).commit();try{main(()->{if(home!=null)home.loadPages();});}catch(Throwable ignored){}}
      out.putString("log",log.toString());
    }
    finish(out.containsKey("error")?0:-1,out);
  }
  static String diff(Map<String,String> a,Map<String,String> b){StringBuilder s=new StringBuilder();for(String k:a.keySet())if(!Objects.equals(a.get(k),b.get(k)))s.append(k).append(' ');return s.toString();}
}
