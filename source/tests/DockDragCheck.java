package dev.glint.launcher;

import android.app.Instrumentation;
import android.content.*;
import android.os.*;
import android.graphics.PointF;
import android.view.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Real held-finger gestures against a disposable launcher's pages and dock. Never run on an owner phone. */
public final class DockDragCheck extends Instrumentation {
  HomeActivity home;int checks;long downTime;
  static final String A="com.android.settings",B="@safari",C="@clock",D="@calendar",E="@calculator",F="@notes";
  public void onCreate(Bundle b){super.onCreate(b);start();}
  void settle(){try{Thread.sleep(90);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}}
  void step(String label){Bundle status=new Bundle();status.putString("step",label);sendStatus(1,status);}
  void require(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
  void main(Runnable task){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{task.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new RuntimeException(error.get());settle();}
  void fixture(List<String> page,List<String> dock,boolean editing)throws Exception{
    main(()->{home.homeDrag.clear();home.closeAll(false);home.setEditing(false);home.pager.go(0,false);
      for(AppGrid g:home.grids)g.setItems(new ArrayList<>());
      ArrayList<AppGrid.Item> items=new ArrayList<>();for(String pkg:page)items.add(new AppGrid.Item(home.label(pkg),pkg));home.grids.get(0).setItems(items);home.dropEmptyPages();home.savePages();home.saveDock(dock);home.setEditing(editing);home.homeHistory.flush();});Thread.sleep(300);settle();
  }
  PointF center(View v){int[] xy=new int[2];v.getLocationOnScreen(xy);return new PointF(xy[0]+v.getWidth()*.5f,xy[1]+v.getHeight()*.5f);}
  PointF pageIcon(String pkg){PointF[] point={null};main(()->{for(AppGrid.Tile t:home.currentGrid().tiles)if(t.item.pkg.equals(pkg))point[0]=center(t.icon);require(point[0]!=null,"Missing page icon "+pkg);});return point[0];}
  PointF dockIcon(String pkg){PointF[] point={null};main(()->{for(int i=0;i<home.dock.getChildCount();i++){View v=home.dock.getChildAt(i);if(pkg.equals(v.getTag()))point[0]=center(((ViewGroup)v).getChildAt(0));}require(point[0]!=null,"Missing dock icon "+pkg);});return point[0];}
  PointF dockSlot(int slot,int count){PointF[] point={null};main(()->{int[] xy=new int[2];home.dock.getLocationOnScreen(xy);point[0]=new PointF(xy[0]+home.dock.getWidth()*(slot+.5f)/count,xy[1]+home.dock.getHeight()*.5f);});return point[0];}
  PointF pageSlot(int slot){PointF[] point={null};main(()->{AppGrid g=home.currentGrid();int[] xy=new int[2];g.getLocationOnScreen(xy);point[0]=new PointF(xy[0]+g.getWidth()*(slot%g.columns+.5f)/g.columns,xy[1]+g.rowPitch*(slot/g.columns+.5f));});return point[0];}
  void event(int action,PointF point){long now=SystemClock.uptimeMillis();if(action==MotionEvent.ACTION_DOWN)downTime=now;MotionEvent e=MotionEvent.obtain(downTime,now,action,point.x,point.y,0);e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);if(!getUiAutomation().injectInputEvent(e,false))throw new AssertionError("Input injection failed");e.recycle();}
  void move(PointF from,PointF to)throws Exception{for(int i=1;i<=16;i++){float t=i/16f;event(MotionEvent.ACTION_MOVE,new PointF(from.x+(to.x-from.x)*t,from.y+(to.y-from.y)*t));Thread.sleep(20);}settle();}
  void drag(PointF from,PointF to,boolean cancel)throws Exception{event(MotionEvent.ACTION_DOWN,from);Thread.sleep(ViewConfiguration.getLongPressTimeout()+160);move(from,to);main(()->{require(home.homeDrag.active(),"Gesture never lifted icon");for(AppGrid g:home.grids)for(AppGrid.Tile tile:g.tiles)require(tile.icon.getColorFilter()==null,"Pressed tint survived pickup");for(Overlay overlay:home.open)require(!(overlay instanceof Overlay.IconMenu),"Menu dimming survived pickup");});event(cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,to);Thread.sleep(450);settle();}
  void swipe(PointF from,PointF to,boolean slowStart)throws Exception{
    event(MotionEvent.ACTION_DOWN,from);Thread.sleep(60);
    PointF movingFrom=from;
    if(slowStart){movingFrom=new PointF(from.x+(to.x>from.x?1:-1)*Glint.dp(home,24),from.y);event(MotionEvent.ACTION_MOVE,movingFrom);Thread.sleep(ViewConfiguration.getLongPressTimeout()+150);require(!home.homeDrag.active(),"Slow swipe became a grab after movement");}
    for(int i=1;i<=18;i++){float t=i/18f;event(MotionEvent.ACTION_MOVE,new PointF(movingFrom.x+(to.x-movingFrom.x)*t,movingFrom.y+(to.y-movingFrom.y)*t));require(!home.homeDrag.active(),"Swipe lifted an icon");Thread.sleep(12);}
    event(MotionEvent.ACTION_UP,to);Thread.sleep(600);
  }
  void checkSwipeIntent()throws Exception{
    for(boolean editing:new boolean[]{false,true}){
      fixture(Arrays.asList(A,C,D,F),Arrays.asList(B),editing);
      main(()->{AppGrid next=home.newGrid();ArrayList<AppGrid.Item> items=new ArrayList<>();items.add(new AppGrid.Item(home.label(E),E));next.setItems(items);home.grids.add(next);home.attachPages();home.savePages();home.setEditing(editing);home.homeHistory.flush();});Thread.sleep(250);
      String[] before={null};main(()->before[0]=home.homeHistory.snapshot());
      PointF point=pageIcon(D);swipe(point,new PointF(Glint.dp(home,24),point.y),false);
      main(()->{require(home.pager.page==1,"Icon swipe did not advance page, editing="+editing);require(home.homeHistory.snapshot().equals(before[0]),"Swipe changed layout");require(home.editingHome==editing,"Swipe changed edit mode");});
      point=pageIcon(E);swipe(point,new PointF(home.root.getWidth()-Glint.dp(home,24),point.y),false);
      main(()->require(home.pager.page==0,"Reverse icon swipe did not return"));
      point=pageIcon(D);swipe(point,new PointF(Glint.dp(home,24),point.y),true);
      main(()->{require(home.pager.page==1,"Slow swipe did not turn page");require(home.homeHistory.snapshot().equals(before[0]),"Slow swipe changed layout");home.pager.go(0,false);});Thread.sleep(200);
      point=dockIcon(B);swipe(point,new PointF(Glint.dp(home,24),point.y),false);
      main(()->{require(home.pager.page==1,"Swipe over dock failed");require(home.homeHistory.snapshot().equals(before[0]),"Dock swipe changed layout");home.pager.go(0,false);});Thread.sleep(200);
      if(editing){
        PointF[] label={null};main(()->{for(AppGrid.Tile tile:home.currentGrid().tiles)if(D.equals(tile.item.pkg))label[0]=center(tile.label);});
        event(MotionEvent.ACTION_DOWN,label[0]);Thread.sleep(ViewConfiguration.getLongPressTimeout()+160);require(!home.homeDrag.active(),"Holding label grabbed icon");
        PointF end=new PointF(Glint.dp(home,24),label[0].y);move(label[0],end);require(!home.homeDrag.active(),"Label swipe grabbed icon");event(MotionEvent.ACTION_UP,end);Thread.sleep(600);main(()->require(home.pager.page==1,"Label swipe failed"));
      }
    }
  }
  boolean onPage(String pkg){for(AppGrid g:home.grids)for(AppGrid.Item item:g.items)if(pkg.equals(item.pkg))return true;return false;}
  void undo(){main(()->{require(home.homeHistory.undo(),"No undo for drag");home.reloadArrangement();});}
  @Override public void onStart(){Bundle result=new Bundle();try{
    home=(HomeActivity)startActivitySync(new Intent(getTargetContext(),HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));settle();
    step("Swipe versus intentional hold");checkSwipeIntent();
    step("Home to Dock and undo");fixture(Arrays.asList(A,C),Arrays.asList(B),false);String[] before={null};main(()->before[0]=home.homeHistory.snapshot());
    drag(pageIcon(A),dockSlot(1,2),false);
    main(()->{require(home.dockApps().equals(Arrays.asList(B,A)),"Home to dock order");require(!onPage(A)&&onPage(C),"Home to dock did not move source");});
    undo();main(()->{require(home.homeHistory.snapshot().equals(before[0]),"Undo did not restore pages and dock together");require(home.homeHistory.redo(),"Redo missing");home.reloadArrangement();require(home.dockApps().equals(Arrays.asList(B,A))&&!onPage(A),"Redo did not restore dock move");});
    step("Dock to Home");fixture(Arrays.asList(C),Arrays.asList(B,A),false);
    drag(dockIcon(A),pageSlot(1),false);main(()->{require(home.dockApps().equals(Arrays.asList(B)),"Dock to Home retained source");require(onPage(A),"Dock to Home lost app");});undo();main(()->require(home.dockApps().equals(Arrays.asList(B,A))&&!onPage(A),"Dock to Home undo split"));
    step("Reorder");fixture(Arrays.asList(C),Arrays.asList(A,B,D),false);
    drag(dockIcon(A),dockSlot(2,3),false);main(()->require(home.dockApps().equals(Arrays.asList(B,D,A)),"Dock reorder right failed"));
    drag(dockIcon(A),dockSlot(0,3),false);main(()->require(home.dockApps().equals(Arrays.asList(A,B,D)),"Dock reorder left failed in editing"));
    step("Full Dock");fixture(Arrays.asList(A),Arrays.asList(B,C,D,E,F),false);main(()->before[0]=home.homeHistory.snapshot());
    drag(pageIcon(A),dockSlot(2,5),false);main(()->require(home.homeHistory.snapshot().equals(before[0]),"Full dock changed layout"));
    step("Empty Dock");fixture(Arrays.asList(A),Collections.emptyList(),false);drag(pageIcon(A),dockSlot(0,1),false);main(()->require(home.dockApps().equals(Arrays.asList(A))&&!onPage(A),"Empty dock failed to accept app"));
    step("Cancellation");fixture(Arrays.asList(A,C),Arrays.asList(B),false);main(()->before[0]=home.homeHistory.snapshot());drag(pageIcon(A),dockSlot(1,2),true);
    main(()->{require(home.homeHistory.snapshot().equals(before[0]),"Cancelled incoming drag changed layout");for(int i=0;i<home.dock.getChildCount();i++)require(home.dock.getChildAt(i).getAlpha()==1&&home.dock.getChildAt(i).getTranslationX()==0,"Dock preview not cleared");});
    drag(dockIcon(B),pageSlot(3),true);main(()->{require(home.homeHistory.snapshot().equals(before[0]),"Cancelled outgoing drag changed layout");require(!home.homeDrag.active(),"Cancel left drag active");});
    step("Existing duplicate");fixture(Arrays.asList(A),Arrays.asList(A,B),false);drag(dockIcon(A),pageSlot(2),false);main(()->{int count=0;for(AppGrid g:home.grids)for(AppGrid.Item item:g.items)if(A.equals(item.pkg))count++;require(count==1&&!home.dockApps().contains(A),"Duplicate app after moving existing dock app to Home");});
    result.putString("result","passed");result.putInt("checks",checks);
  }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}finish(result.containsKey("error")?0:-1,result);}
}
