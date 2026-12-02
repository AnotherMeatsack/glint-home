package dev.glint.launcher;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Exercises the real Library views while paused at specific swipe positions, without opening Home. */
public final class LibraryMotionCheck extends Instrumentation {
  @Override public void onCreate(Bundle args){super.onCreate(args);start();}

  @Override public void onStart(){
    Bundle result=new Bundle();
    runOnMainSync(()->{
      try{result.putString("animated",Boolean.toString(check(getTargetContext())));result.putString("result","passed");}
      catch(Throwable failure){result.putString("error",failure.toString());}
    });
    finish(result.containsKey("error")?0:-1,result);
  }

  private static boolean check(Context context){
    LibraryPanel panel=new LibraryPanel(context,new EmptyHost());
    ArrayList<AppCategories.Folder> folders=new ArrayList<>();
    for(int i=0;i<2;i++){
      AppCategories.Folder folder=new AppCategories.Folder("Category "+i);
      for(int j=0;j<4;j++)folder.apps.add(new Host.App("App "+j,"fixture."+i+"."+j));
      folders.add(folder);
    }
    panel.buildFolders(folders);
    panel.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(2340,View.MeasureSpec.EXACTLY));
    panel.layout(0,0,1080,2340);
    for(View cell:panel.cells){
      LibraryPanel.FolderTile tile=(LibraryPanel.FolderTile)((LinearLayout)cell).getChildAt(0);
      View icon=tile.big[0];
      Glint.GlassDrawable glass=(Glint.GlassDrawable)tile.getBackground();
      glass.setBounds(0,0,tile.getWidth(),tile.getHeight());
      android.graphics.Path template=Squircle.icon(icon.getWidth());
      android.graphics.Matrix enlarge=new android.graphics.Matrix();
      float ratio=tile.getWidth()/(float)icon.getWidth();
      enlarge.setScale(ratio,ratio);template.transform(enlarge);
      android.graphics.Region bounds=new android.graphics.Region(0,0,tile.getWidth(),tile.getHeight());
      android.graphics.Region reference=new android.graphics.Region(),actual=new android.graphics.Region();
      reference.setPath(template,bounds);actual.setPath(glass.path,bounds);
      if(!reference.equals(actual))throw new AssertionError("Folder silhouette differs from scaled app mask");
      float[] positions={0,.12f,.3f,.55f,.8f,1};
      float[][] snapshots=new float[positions.length][4];
      for(int phase=0;phase<positions.length;phase++){
        panel.progress.snapQuiet(positions[phase]);
        snapshots[phase]=new float[]{icon.getScaleX(),icon.getAlpha(),cell.getScaleX(),cell.getAlpha()};
        near(icon.getTranslationX(),0,"icon horizontal drift");
        near(icon.getTranslationY(),0,"icon vertical drift");
        near(cell.getTranslationY(),0,"folder vertical drift");
        if(icon.getScaleX()<.59f||icon.getScaleX()>1.06f)throw new AssertionError("Unbounded icon pop");
      }
      if(panel.animateFolders){
        if(!(snapshots[0][0]<snapshots[4][0]&&snapshots[0][1]<snapshots[4][1]))
          throw new AssertionError("Suggested-app pop must reveal icons in their slots");
        if(!(snapshots[0][2]<snapshots[4][2]&&snapshots[0][3]<snapshots[4][3]))
          throw new AssertionError("Folder cards must reveal with the page");
      }else{
        for(float[] sample:snapshots){near(sample[0],1,"reduced-motion scale");near(sample[1],1,"reduced-motion opacity");}
      }
      for(int phase=positions.length-1;phase>=0;phase--){
        panel.progress.snapQuiet(positions[phase]);
        near(icon.getScaleX(),snapshots[phase][0],"reverse icon scale");
        near(icon.getAlpha(),snapshots[phase][1],"reverse icon opacity");
        near(cell.getScaleX(),snapshots[phase][2],"reverse folder scale");
        near(cell.getAlpha(),snapshots[phase][3],"reverse folder opacity");
      }
      panel.progress.snapQuiet(1);
      near(icon.getScaleX(),1,"resting scale");near(icon.getAlpha(),1,"resting opacity");
      near(cell.getScaleX(),1,"resting folder scale");near(cell.getAlpha(),1,"resting folder opacity");
    }
    checkSwipeOwnership(context,folders);
    return panel.animateFolders;
  }
  /** A scrolling child may catch its old fling and disallow interception before a new swipe has an axis. */
  private static void checkSwipeOwnership(Context context,ArrayList<AppCategories.Folder> folders){
    LibraryPanel panel=fixture(context,folders);
    long now=android.os.SystemClock.uptimeMillis();
    touch(panel,now,0,android.view.MotionEvent.ACTION_DOWN,100,1200);
    panel.shelfScroll.requestDisallowInterceptTouchEvent(true);
    touch(panel,now,10,android.view.MotionEvent.ACTION_MOVE,102,1200);
    touch(panel,now,30,android.view.MotionEvent.ACTION_MOVE,200,1200);
    touch(panel,now,60,android.view.MotionEvent.ACTION_MOVE,1000,1200);
    touch(panel,now,80,android.view.MotionEvent.ACTION_UP,1000,1200);
    if(!panel.swipedOut||!panel.closing)throw new AssertionError("Caught scroll must yield to a new horizontal page swipe");
    panel.progress.stop();

    panel=fixture(context,folders);now+=100;
    touch(panel,now,0,android.view.MotionEvent.ACTION_DOWN,100,1200);
    touch(panel,now,20,android.view.MotionEvent.ACTION_MOVE,105,1350);
    touch(panel,now,40,android.view.MotionEvent.ACTION_MOVE,1000,1350);
    touch(panel,now,60,android.view.MotionEvent.ACTION_UP,1000,1350);
    if(panel.swipedOut||panel.closing)throw new AssertionError("An established vertical drag must not become a Back swipe");
    panel.progress.stop();

    panel=fixture(context,folders);now+=500;
    touch(panel,now,0,android.view.MotionEvent.ACTION_DOWN,100,1200);
    touch(panel,now,20,android.view.MotionEvent.ACTION_MOVE,200,1200);
    touch(panel,now,40,android.view.MotionEvent.ACTION_MOVE,300,1200);
    touch(panel,now,350,android.view.MotionEvent.ACTION_UP,300,1200);
    if(panel.swipedOut||panel.closing)throw new AssertionError("Holding a short drag must not preserve an old fling velocity");
    panel.progress.stop();

    panel=fixture(context,folders);now+=500;
    touch(panel,now,0,android.view.MotionEvent.ACTION_DOWN,100,1200);
    touch(panel,now,20,android.view.MotionEvent.ACTION_MOVE,200,1200);
    touch(panel,now,40,android.view.MotionEvent.ACTION_MOVE,400,1200);
    touch(panel,now,60,android.view.MotionEvent.ACTION_MOVE,600,1200);
    touch(panel,now,80,android.view.MotionEvent.ACTION_MOVE,800,1200);
    touch(panel,now,100,android.view.MotionEvent.ACTION_MOVE,1000,1200);
    touch(panel,now,120,android.view.MotionEvent.ACTION_MOVE,900,1200);
    touch(panel,now,140,android.view.MotionEvent.ACTION_MOVE,800,1200);
    touch(panel,now,160,android.view.MotionEvent.ACTION_MOVE,700,1200);
    touch(panel,now,180,android.view.MotionEvent.ACTION_UP,700,1200);
    if(panel.swipedOut||panel.closing)throw new AssertionError("A deliberate reversal must cancel the exit");
    panel.progress.stop();

    panel=fixture(context,folders);now+=500;
    float jitter=Math.max(panel.slop*2,Glint.dp(context,18))*.5f;
    touch(panel,now,0,android.view.MotionEvent.ACTION_DOWN,100,1200);
    touch(panel,now,20,android.view.MotionEvent.ACTION_MOVE,200,1200);
    touch(panel,now,40,android.view.MotionEvent.ACTION_MOVE,400,1200);
    touch(panel,now,60,android.view.MotionEvent.ACTION_MOVE,600,1200);
    touch(panel,now,80,android.view.MotionEvent.ACTION_MOVE,800,1200);
    touch(panel,now,100,android.view.MotionEvent.ACTION_MOVE,1000,1200);
    touch(panel,now,120,android.view.MotionEvent.ACTION_MOVE,1000-jitter*.5f,1200);
    touch(panel,now,140,android.view.MotionEvent.ACTION_MOVE,1000-jitter,1200);
    touch(panel,now,160,android.view.MotionEvent.ACTION_UP,1000-jitter,1200);
    if(!panel.swipedOut||!panel.closing)throw new AssertionError("A tiny endpoint correction must not undo a completed swipe");
    panel.progress.stop();
  }
  private static LibraryPanel fixture(Context context,ArrayList<AppCategories.Folder> folders){
    LibraryPanel panel=new LibraryPanel(context,new EmptyHost());panel.buildFolders(folders);
    panel.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2340,View.MeasureSpec.EXACTLY));
    panel.layout(0,0,1080,2340);panel.progress.snapQuiet(1);return panel;
  }
  private static void touch(LibraryPanel panel,long start,long elapsed,int action,float x,float y){
    android.view.MotionEvent event=android.view.MotionEvent.obtain(start,start+elapsed,action,x,y,0);
    try{panel.dispatchTouchEvent(event);}finally{event.recycle();}
  }
  private static void near(float actual,float expected,String label){
    if(Math.abs(actual-expected)>.001f)throw new AssertionError(label+": "+actual+" vs "+expected);
  }

  private static final class EmptyHost implements Host {
    public SearchPanel beginLibrarySearch(LibraryPanel origin){return null;}

    final Bitmap art=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888);
    public List<App> apps(){return Collections.emptyList();}
    public List<CalendarFeed.Event> events(){return Collections.emptyList();}
    public Bitmap cachedIcon(String pkg,int px){return art;}
    public void icon(String pkg,int px,IconDone done){done.done(art);}
    public int launches(String pkg){return 0;}
    public boolean pinned(String pkg){return false;}
    public void pin(String name,String pkg){throw new AssertionError();}
    public void launch(String pkg,View from){throw new AssertionError();}
    public void openWallpaper(){} public void openSettings(){throw new AssertionError();}
    public void openEvent(CalendarFeed.Event event,View from){throw new AssertionError();}
    public void ask(String provider,String text){throw new AssertionError();}
    public void web(String query){throw new AssertionError();}
  }
}
