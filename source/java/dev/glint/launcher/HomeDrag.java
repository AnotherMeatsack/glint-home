package dev.glint.launcher;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Bundle;
import android.os.Build;
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.*;

/** One finger owns the lift from pickup to landing, independently of the page underneath it. */
final class HomeDrag {
  static final float LIFT_SCALE=1.16f;
  private static final float[] LAND_SCALE={.36f,.62f};
  final HomeActivity home;
  final ArrayList<AppGrid.Item> held=new ArrayList<>();
  final int[] loc=new int[2],rootLoc=new int[2];
  final Rect visible=new Rect();
  int primary=-1,secondary=-1,originalPage,originalPages,slot=-1,edge;
  final ArrayList<ValueAnimator> pickups=new ArrayList<>();
  float downX,downY,rawX,rawY,grabX,grabY,secondX,secondY;
  boolean motion,frameQueued,fastWindow;
  float originalRate,dragRate;
  boolean fromSearch,moved,cancelChild,finishingTouch,edgeLatched;
  View dockDownIcon;
  String dockDownPkg;
  boolean dockHeld,dockHover;
  int dockSlot=-1;
  ArrayList<String> dockBefore=new ArrayList<>();
  AppGrid target;
  AppGrid.Tile secondTile,folderTarget;
  boolean folderReady,secondPaging;
  float secondStart;
  int secondPage;
  View edgeCue;
  Pile pile,landing;
  final Runnable turn=this::turnPage,armFolder=this::armFolder,releaseRate=this::releaseRate;
  final Runnable refresh=()->{frameQueued=false;update();};
  HomeDrag(HomeActivity home){this.home=home;}
  boolean active(){return pile!=null;}
  int dp(float x){return Glint.dp(home,x);}

  void requestDragRate(){
    home.handler.removeCallbacks(releaseRate);
    if(!motion)return;
    Window window=home.getWindow();
    WindowManager.LayoutParams params=window.getAttributes();
    dragRate=EdgeGlow.highestRate(home.root.getDisplay());
    if(!fastWindow&&params.preferredRefreshRate<dragRate){
      originalRate=params.preferredRefreshRate;
      params.preferredRefreshRate=dragRate;window.setAttributes(params);fastWindow=true;
    }
    if(Build.VERSION.SDK_INT>=35)pile.setRequestedFrameRate(dragRate);
  }
  void releaseRate(){
    home.handler.removeCallbacks(releaseRate);
    if(!fastWindow)return;
    fastWindow=false;
    Window window=home.getWindow();
    WindowManager.LayoutParams params=window.getAttributes();
    if(params.preferredRefreshRate==dragRate){params.preferredRefreshRate=originalRate;window.setAttributes(params);}
  }

  void observe(MotionEvent e){
    int action=e.getActionMasked();
    if(action==MotionEvent.ACTION_DOWN){
      if(active())clear();
      finishingTouch=false;primary=e.getPointerId(0);
      downX=rawX=e.getRawX();downY=rawY=e.getRawY();
      dockDownIcon=null;dockDownPkg=null;dockHeld=false;
      if(home.open.isEmpty())for(int i=0;i<home.dock.getChildCount();i++){
        View cell=home.dock.getChildAt(i);
        View icon=((android.view.ViewGroup)cell).getChildAt(0);
        if(icon.getGlobalVisibleRect(visible)){
          visible.inset(-dp(8),-dp(8));
          if(visible.contains((int)rawX,(int)rawY)){dockDownPkg=(String)cell.getTag();dockDownIcon=icon;break;}
        }
      }
    }else if(!active()&&!finishingTouch&&primary>=0){
      int i=e.findPointerIndex(primary);
      if(i>=0){rawX=e.getRawX(i);rawY=e.getRawY(i);}
      if(action==MotionEvent.ACTION_MOVE&&dockDownPkg!=null&&dockHeld&&Math.hypot(rawX-downX,rawY-downY)>ViewConfiguration.get(home).getScaledTouchSlop()){
        fromDock(dockDownPkg,dockDownIcon);return;
      }
      if(action==MotionEvent.ACTION_MOVE&&!dockHeld&&Math.hypot(rawX-downX,rawY-downY)>ViewConfiguration.get(home).getScaledTouchSlop()){
        dockDownPkg=null;dockDownIcon=null;
      }
      AppGrid g=home.currentGrid();
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){primary=-1;dockDownIcon=null;dockDownPkg=null;dockHeld=false;}
      if(action==MotionEvent.ACTION_POINTER_DOWN&&g!=null&&g.downTile!=null&&g.longPressed)
        fromHome(g,g.downTile);
    }
  }

  void bind(View tile,View icon,Host.App result,SearchPanel search){
    tile.setOnLongClickListener(v->{
      if(active()||primary<0)return false;
      AppGrid.Item item=null;
      AppGrid current=home.currentGrid();
      if(current!=null)item=find(current,result.pkg);
      for(AppGrid g:home.grids)if(item==null)item=find(g,result.pkg);
      if(item==null)item=new AppGrid.Item(result.name,result.pkg);
      start(item,icon,true,1);search.close();
      if(home.pager.position<0)home.pager.go(0,false);
      return true;
    });
    tile.setAccessibilityDelegate(new View.AccessibilityDelegate(){
      @Override public void onInitializeAccessibilityNodeInfo(View v,AccessibilityNodeInfo info){
        super.onInitializeAccessibilityNodeInfo(v,info);
        if(!home.pinned(result.pkg))info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.add_search_app_to_home,"Add to Home screen"));
      }
      @Override public boolean performAccessibilityAction(View v,int action,Bundle args){
        if(action==R.id.add_search_app_to_home&&!home.pinned(result.pkg)){
          home.pin(result.name,result.pkg);search.close();return true;
        }
        return super.performAccessibilityAction(v,action,args);
      }
    });
  }

  static AppGrid.Item find(AppGrid grid,String pkg){
    for(AppGrid.Item item:grid.items)if(item.pkg.equals(pkg))return item;
    return null;
  }

  void fromHome(AppGrid grid,AppGrid.Tile tile){
    if(active()||primary<0||tile.item.empty()||!grid.tiles.contains(tile))return;
    float scale=tile.icon.getScaleX();
    for(Overlay panel:home.open)if(panel instanceof Overlay.IconMenu){
      Overlay.IconMenu menu=(Overlay.IconMenu)panel;
      if(menu.anchorView==tile.icon)scale=menu.lifted.getScaleX();
    }
    home.menuMoved();home.setEditing(true);start(tile.item,tile.icon,false,scale);
  }

  void holdDock(String pkg,View icon){
    if(active())return;
    if(primary<0){Haptics.pick(icon);home.showMenu(new AppGrid.Item(home.label(pkg),pkg),-1,icon);return;}
    if(!pkg.equals(dockDownPkg)||icon!=dockDownIcon)return;
    if(home.editingHome){fromDock(pkg,icon);return;}
    dockHeld=true;Haptics.pick(icon);
    home.showMenu(new AppGrid.Item(home.label(pkg),pkg),-1,icon);
    icon.getParent().requestDisallowInterceptTouchEvent(true);
  }
  void fromDock(String pkg,View icon){
    if(active()||primary<0||!home.dockApps().contains(pkg))return;
    float scale=icon.getScaleX();
    for(Overlay panel:home.open)if(panel instanceof Overlay.IconMenu&&((Overlay.IconMenu)panel).anchorView==icon)scale=((Overlay.IconMenu)panel).lifted.getScaleX();
    AppGrid.Item item=null;
    for(AppGrid g:home.grids)if(item==null)item=find(g,pkg);
    if(item==null)item=new AppGrid.Item(home.label(pkg),pkg);
    home.menuMoved();home.setEditing(true);start(item,icon,false,scale);
  }

  void start(AppGrid.Item item,View icon,boolean search,float sourceScale){
    if(icon instanceof ImageView)AppGrid.cancelPress((ImageView)icon);
    removeLanding();originalPage=home.pager.page;originalPages=home.grids.size();
    held.add(item);fromSearch=search;cancelChild=true;moved=false;dockBefore=home.dockApps();dockHover=false;dockSlot=-1;
    int size=home.grid.iconPx;
    icon.getLocationOnScreen(loc);
    grabX=Math.max(0,Math.min(size,(downX-loc[0])*size/Math.max(1,icon.getWidth())));
    grabY=Math.max(0,Math.min(size,(downY-loc[1])*size/Math.max(1,icon.getHeight())));
    pile=new Pile(size);pile.add(item);home.root.addView(pile,new FrameLayout.LayoutParams(pile.extent,pile.extent));
    pile.setPivotX(pile.pad+grabX);pile.setPivotY(pile.pad+grabY);
    motion=StudioMotion.enabled(home);requestDragRate();
    if(motion){
      float initial=Math.max(.8f,Math.min(LIFT_SCALE,sourceScale*icon.getWidth()/(float)size));
      Spring.on(pile,Spring.SCALE).snapQuiet(initial);Spring.to(pile,Spring.SCALE,LIFT_SCALE,Spring.SNAPPY);
    }
    home.holdArmed=false;home.handler.removeCallbacks(home.holdEmpty);
    Haptics.pick(pile);project();update();
  }

  void touch(MotionEvent e){
    int action=e.getActionMasked(),idx=e.getActionIndex();
    if(!active()){
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)finishingTouch=false;
      return;
    }
    if(action==MotionEvent.ACTION_CANCEL){clear();return;}
    int first=e.findPointerIndex(primary);
    if(first<0){clear();return;}
    rawX=e.getRawX(first);rawY=e.getRawY(first);
    if(action==MotionEvent.ACTION_MOVE)onPageMotion();else update();
    if(action==MotionEvent.ACTION_POINTER_DOWN&&secondary<0&&e.getPointerId(idx)!=primary){
      secondary=e.getPointerId(idx);secondX=e.getRawX(idx);secondY=e.getRawY(idx);
      secondTile=tileUnder(secondX,secondY);secondPage=home.pager.page;secondStart=home.pager.position;
      home.handler.removeCallbacks(turn);edge=0;showEdge(0);
    }
    if(secondary>=0){
      int other=e.findPointerIndex(secondary);
      if(other>=0){
        float dx=e.getRawX(other)-secondX,dy=e.getRawY(other)-secondY;
        int slop=ViewConfiguration.get(home).getScaledTouchSlop();
        if(Math.hypot(dx,dy)>slop)secondTile=null;
        if(!secondPaging&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.35f){
          secondPaging=true;moved=true;secondStart=home.pager.position;setFolder(null);
        }
        if(secondPaging){
          float pos=secondStart-dx/Math.max(1,home.pager.width());
          home.pager.drag(pos,0,home.grids.size()-1);
          if(action==MotionEvent.ACTION_UP||(action==MotionEvent.ACTION_POINTER_UP&&(e.getPointerId(idx)==primary||e.getPointerId(idx)==secondary))){
            int next=secondPage;
            if(Math.abs(dx)>Math.min(dp(52),home.pager.width()*.17f))next+=(dx<0?1:-1)*home.pager.span;
            next=Math.max(0,Math.min(home.grids.size()-1,next));
            secondPaging=false;home.pager.go(next,true);if(next!=secondPage)Haptics.tick(pile);
            update();
          }
        }
      }
      if(action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(idx)==secondary){
        if(secondTile!=null&&!held.contains(secondTile.item)){
          held.add(secondTile.item);pile.add(secondTile.item);animatePickup(secondTile);setFolder(null);
          Haptics.tick(pile);project();pile.announceForAccessibility(held.size()+" apps selected");
        }
        secondTile=null;secondary=-1;
      }
    }
    if(action==MotionEvent.ACTION_UP||(action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(idx)==primary)){
      finishingTouch=action==MotionEvent.ACTION_POINTER_UP;
      if((moved||held.size()>1)&&dockHover&&home.resumed){
        if(dockSlot>=0)dropDock();else{home.toast("Dock is full. Move an app out first.");clear();}
      }
      else if((moved||held.size()>1)&&target!=null&&slot>=0&&home.resumed)drop();
      else if(!moved&&!fromSearch&&motion&&held.size()==1){
        AppGrid.Item item=held.get(0);float scale=pile.getScaleX();
        clear();
        for(AppGrid.Tile tile:home.currentGrid().tiles)if(tile.item==item){settleIcon(tile.icon,scale);break;}
      }else clear();
    }
  }

  void animatePickup(AppGrid.Tile tile){
    if(!motion)return;
    ImageView sprite=new ImageView(home);
    sprite.setImageBitmap(home.icon(tile.item.pkg,pile.size));
    sprite.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    tile.icon.getLocationOnScreen(loc);
    float startX=loc[0]-rootLoc[0],startY=loc[1]-rootLoc[1];
    int size=pile.size;
    home.root.addView(sprite,new FrameLayout.LayoutParams(size,size));
    sprite.setX(startX);sprite.setY(startY);
    ValueAnimator flight=ValueAnimator.ofFloat(0,1);
    flight.setDuration(180);
    flight.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
    flight.addUpdateListener(a->{
      if(!active())return;
      float fraction=(float)a.getAnimatedValue();
      sprite.setX(startX+(pile.getX()+pile.pad+dp(3)-startX)*fraction);
      sprite.setY(startY+(pile.getY()+pile.pad-dp(3)-startY)*fraction);
      sprite.setAlpha(1-fraction*fraction);
    });
    flight.addListener(new android.animation.AnimatorListenerAdapter(){
      @Override public void onAnimationEnd(android.animation.Animator a){home.root.removeView(sprite);pickups.remove(flight);}
    });
    pickups.add(flight);flight.start();
  }

  AppGrid.Tile tileUnder(float x,float y){
    AppGrid g=home.currentGrid();if(g==null||!g.getGlobalVisibleRect(visible)||!visible.contains((int)x,(int)y))return null;
    for(AppGrid.Tile tile:g.tiles){
      if(tile.item.empty()||held.contains(tile.item)||tile.getAlpha()<.1f)continue;
      if(tile.getGlobalVisibleRect(visible)&&visible.contains((int)x,(int)y))return tile;
    }
    return null;
  }

  void update(){
    if(!active())return;
    home.root.getLocationOnScreen(rootLoc);
    pile.setTranslationX(rawX-rootLoc[0]-grabX-pile.pad);
    pile.setTranslationY(rawY-rootLoc[1]-grabY-pile.pad);
    moved|=Math.hypot(rawX-downX,rawY-downY)>ViewConfiguration.get(home).getScaledTouchSlop();
    boolean wasDock=dockHover;int oldDockSlot=dockSlot;
    dockHover=home.dock.getAlpha()>.5f&&home.dock.getGlobalVisibleRect(visible)&&visible.contains((int)rawX,(int)rawY);
    dockSlot=-1;
    if(dockHover){
      ArrayList<String> remaining=dockRemainder();
      if(remaining.size()+held.size()<=5){
        float x=(rawX-visible.left)/(float)Math.max(1,visible.width());
        dockSlot=Math.max(0,Math.min(remaining.size(),(int)(x*(remaining.size()+held.size()))));
      }
      home.handler.removeCallbacks(turn);edge=0;showEdge(0);setFolder(null);target=null;slot=-1;
      if(!wasDock||oldDockSlot!=dockSlot)project();
      return;
    }
    AppGrid g=home.gridAt(rawX);   // a spread shows two pages: the one under the finger takes the icon
    if(g==null)return;
    g.getLocationOnScreen(loc);
    float x=rawX-loc[0]+(home.pager.page-home.pager.position)*home.pager.width(),y=rawY-loc[1];
    int gridWidth=g.getWidth(),gridHeight=g.getHeight();
    if(gridWidth==0&&home.pager.page>0){
      home.pager.getLocationOnScreen(loc);
      int inset=Glint.dp(home,10);
      x=rawX-loc[0]-inset;y=rawY-loc[1];
      gridWidth=home.pager.getWidth()-2*inset;gridHeight=home.pager.getHeight();
    }
    boolean inRows=y>=0&&y<Math.min(gridHeight,(long)g.maxRows*g.rowPitch);
    float left=rawX-rootLoc[0],width=home.root.getWidth();int band=dp(44);
    home.pager.getLocationOnScreen(loc);
    boolean inPager=rawY>=loc[1]&&rawY<loc[1]+home.pager.getHeight();
    int dir=moved&&inPager&&secondary<0?(left<band?-1:left>width-band?1:0):0;
    if(dir<0&&home.pager.page==0||dir>0&&home.pager.page+home.pager.span-1>=home.grids.size()-1&&home.grids.size()>originalPages)dir=0;
    if(dir==0)edgeLatched=false;
    if(dir!=edge){
      home.handler.removeCallbacks(turn);edge=dir;
      showEdge(edgeLatched?0:dir);
      if(dir!=0&&!edgeLatched)home.handler.postDelayed(turn,250);
    }
    boolean settled=Math.abs(home.pager.position-home.pager.page)<.06f;
    int next=-1;
    if(moved&&inRows&&gridWidth>0&&left>=0&&left<width){
      if((x>=0&&x<gridWidth)||dir!=0)next=g.slotAt(x,y,gridWidth);
    }
    if(g==target&&next>=0&&slot>=0&&next!=slot&&dir==0){
      // A finger resting on a cell boundary should not repeatedly retarget its neighbours.
      float cell=gridWidth/(float)g.columns;
      float leftCell=(slot%g.columns)*cell,topCell=(slot/g.columns)*g.rowPitch,inset=dp(5);
      if(x>=leftCell-inset&&x<leftCell+cell+inset&&y>=topCell-inset&&y<topCell+g.rowPitch+inset)next=slot;
    }
    if(next>=0)next=Math.min(next,Math.max(0,g.capacity()-held.size()));
    boolean changed=g!=target||next!=slot;
    target=g;slot=next;
    AppGrid.Tile candidate=null;
    if(settled&&!secondPaging&&!fromSearch&&held.size()==1&&!Folders.is(held.get(0).pkg)&&next>=0&&dir==0){
      // A neighbour can already be sliding out of this cell. Its resting centre remains
      // a folder target, then the dwell waits for the artwork to settle under the finger.
      if(next<g.tiles.size()){
        AppGrid.Tile over=g.tiles.get(next);
        float cx=over.getLeft()+over.getWidth()/2f;
        float cy=over.getTop()+over.icon.getTop()+over.icon.getHeight()/2f;
        if(!over.item.empty()&&!held.contains(over.item)&&Math.abs(x-cx)<g.iconPx*.29f&&Math.abs(y-cy)<g.iconPx*.29f)candidate=over;
      }
    }
    boolean changedFolder=folderTarget!=candidate;
    setFolder(candidate);
    if(changed||changedFolder||wasDock)project();
  }

  void onPageMotion(){
    if(active()&&!frameQueued){frameQueued=true;home.root.postOnAnimation(refresh);}
  }
  void showEdge(int dir){
    if(edgeCue!=null){home.root.removeView(edgeCue);edgeCue=null;}
    if(dir==0)return;
    edgeCue=new View(home);edgeCue.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
    shape.setColor(0xb3ffffff);shape.setCornerRadius(dp(3));edgeCue.setBackground(shape);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(4),dp(56),Gravity.CENTER_VERTICAL|(dir<0?Gravity.LEFT:Gravity.RIGHT));
    lp.leftMargin=lp.rightMargin=dp(3);home.root.addView(edgeCue,lp);
  }
  void turnPage(){
    if(!active()||edge==0)return;
    int next=home.pager.page+edge*home.pager.span;if(next<0)return;
    if(next>=home.grids.size()){
      if(home.grids.size()>originalPages)return;
      AppGrid g=home.newGrid();g.setEditing(home.editingHome);home.grids.add(g);home.attachPages();
    }
    showEdge(0);edgeLatched=true;setFolder(null);target=null;slot=-1;project();
    home.pager.go(next,true);Haptics.tick(home.pager);
  }

  void setFolder(AppGrid.Tile next){
    if(folderTarget==next)return;
    home.handler.removeCallbacks(armFolder);
    if(folderReady&&folderTarget!=null)Spring.to(folderTarget.icon,Spring.SCALE,1,Spring.SNAPPY);
    folderTarget=next;folderReady=false;
    if(next!=null)home.handler.postDelayed(armFolder,480);
  }
  void armFolder(){
    if(!active()||folderTarget==null)return;
    folderTarget.icon.getLocationOnScreen(loc);
    if(Math.abs(rawX-loc[0]-folderTarget.icon.getWidth()/2f)>target.iconPx*.4f||
        Math.abs(rawY-loc[1]-folderTarget.icon.getHeight()/2f)>target.iconPx*.4f)return;
    folderReady=true;project();Spring.to(folderTarget.icon,Spring.SCALE,1.12f,Spring.SNAPPY);Haptics.tick(pile);
  }

  ArrayList<AppGrid.Item> order(AppGrid g,boolean merge){
    ArrayList<AppGrid.Item> out=new ArrayList<>(g.items);
    boolean insert=g==target&&slot>=0&&!merge;
    if(!insert&&Collections.disjoint(out,held))return out;
    boolean occupied=insert&&slot<out.size()&&!out.get(slot).empty();
    for(int i=out.size()-1;i>=0;i--)if(held.contains(out.get(i))){
      if(occupied&&!fromSearch)out.remove(i);else out.set(i,AppGrid.Item.gap());
    }
    if(insert){
      for(int i=0;i<held.size();i++){
        int at=slot+i;
        while(out.size()<at)out.add(AppGrid.Item.gap());
        // Shift just the run up to the next empty cell.
        for(int j=at;j<out.size();j++)if(out.get(j).empty()){out.remove(j);break;}
        out.add(at,held.get(i));
      }
    }
    while(!out.isEmpty()&&out.get(out.size()-1).empty())out.remove(out.size()-1);
    return out;
  }

  boolean holdsPackage(String pkg){for(AppGrid.Item item:held)if(item.pkg.equals(pkg))return true;return false;}
  ArrayList<String> dockRemainder(){ArrayList<String> remaining=new ArrayList<>(dockBefore);remaining.removeIf(this::holdsPackage);return remaining;}
  ArrayList<String> dockOrder(){
    ArrayList<String> result=dockRemainder();int at=Math.max(0,Math.min(dockSlot,result.size()));
    for(AppGrid.Item item:held)result.add(at++,item.pkg);
    return result;
  }

  void project(){
    ArrayList<String> dockOrder=dockHover&&dockSlot>=0?dockOrder():dockRemainder();
    float dockWidth=home.dock.getWidth();
    for(int i=0;i<home.dock.getChildCount();i++){
      View cell=home.dock.getChildAt(i);String pkg=(String)cell.getTag();int next=dockOrder.indexOf(pkg);
      cell.setAlpha(holdsPackage(pkg)?0:1);
      if(next>=0){float x=(next+.5f)*dockWidth/Math.max(1,dockOrder.size())-(cell.getLeft()+cell.getWidth()*.5f);slide(cell,Spring.X,x,motion);}
    }
    for(AppGrid g:home.grids){
      ArrayList<AppGrid.Item> order=g==target&&slot>=0?order(g,folderTarget!=null):null;
      for(int i=0;i<g.tiles.size();i++){
        AppGrid.Tile tile=g.tiles.get(i);if(tile.item.empty())continue;
        int next=order==null?i:order.indexOf(tile.item);
        boolean hidden=held.contains(tile.item)||next<0||next>=g.capacity();
        tile.setAlpha(hidden?0:1);
        if(hidden)continue;
        float x=(next%g.columns-i%g.columns)*(g.getWidth()/g.columns);
        float y=(next/g.columns-i/g.columns)*g.rowPitch;
        slide(tile,Spring.X,x,motion);slide(tile,Spring.Y,y,motion);
      }
    }
  }
  static void slide(View view,String property,float value,boolean motion){
    Spring spring=Spring.on(view,property);
    if(!motion)spring.snapQuiet(value);
    else if(!spring.running&&Math.abs(spring.value-value)<.25f)return;
    else if(!spring.running||spring.target!=value)spring.tune(Spring.SNAPPY).to(value);
  }

  void settleIcon(View icon,float scale){
    Spring spring=Spring.on(icon,Spring.SCALE);
    spring.snapQuiet(scale);spring.tune(LAND_SCALE).to(1);
  }

  void drop(){
    AppGrid dest=target;AppGrid.Item first=held.get(0);
    AppGrid.Item folder=folderReady&&folderTarget!=null?folderTarget.item:null;
    IdentityHashMap<AppGrid.Item,PointF> before=new IdentityHashMap<>();
    for(AppGrid.Tile tile:dest.tiles)if(tile.getAlpha()>.5f&&!tile.item.empty()){
      tile.getLocationOnScreen(loc);before.put(tile.item,new PointF(loc[0],loc[1]));
    }
    ArrayList<AppGrid.Item> batch=new ArrayList<>(held);
    ArrayList<String> nextDock=dockRemainder();boolean dockChanged=!nextDock.equals(dockBefore);
    home.homeHistory.flush();
    for(AppGrid g:home.grids){
      ArrayList<AppGrid.Item> updated=order(g,folder!=null);
      if(!g.items.equals(updated))g.setDragOrder(updated);
    }
    Pile lifted=pile;float releaseScale=lifted.getScaleX();reset();home.fitPages(dest);
    if(folder!=null)home.merge(dest,first,folder);
    else{if(batch.size()>1||dockChanged)home.dropEmptyPages();home.savePages();}
    if(dockChanged)home.writeDock(nextDock);
    home.homeHistory.flush();
    // Home never changes shape under a drag; now that it's over, a page made by this drag can turn into a spread.
    home.shapeAfterDrag();
    home.updateBadges();Haptics.drop(lifted);
    home.root.announceForAccessibility(batch.size()==1?first.name+" placed on Home":batch.size()+" apps placed on Home");
    boolean animate=folder==null&&motion;
    if(animate)home.handler.postDelayed(releaseRate,350);else releaseRate();
    if(!animate){home.root.removeView(lifted);restoreTiles();return;}
    landing=lifted;
    // Use the real, newly laid-out destination icons for the release spring.
    home.root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
      public boolean onPreDraw(){
        home.root.getViewTreeObserver().removeOnPreDrawListener(this);
        if(landing!=lifted)return true;
        restoreTiles();
        for(AppGrid.Tile tile:dest.tiles){
          if(tile.item.empty())continue;
          tile.getLocationOnScreen(loc);PointF old=before.get(tile.item);
          int i=batch.indexOf(tile.item);
          if(i>=0){
            Spring.on(tile.icon,Spring.SCALE).snapQuiet(1);
            tile.icon.getLocationOnScreen(loc);
            float offset=Math.min(2,i)*dp(3)*releaseScale;
            float half=lifted.size*.5f;
            old=new PointF(rawX+(half-grabX)*releaseScale-half+offset,
                rawY+(half-grabY)*releaseScale-half-offset);
            settleIcon(tile.icon,releaseScale);
          }
          if(old!=null){
            Spring.on(tile,Spring.X).snapQuiet(old.x-loc[0]);Spring.on(tile,Spring.Y).snapQuiet(old.y-loc[1]);
            if(i>=0){
              Spring.on(tile,Spring.X).tune(Spring.STANDARD).to(0);
              Spring.on(tile,Spring.Y).tune(Spring.STANDARD).to(0);
            }else{slide(tile,Spring.X,0,true);slide(tile,Spring.Y,0,true);}
          }
        }
        removeLanding();return true;
      }
    });
    home.root.invalidate();
  }

  void dropDock(){
    ArrayList<String> nextDock=dockOrder();
    if(nextDock.size()>5){clear();return;}
    ArrayList<AppGrid.Item> batch=new ArrayList<>(held);
    home.homeHistory.flush();
    for(AppGrid g:home.grids){
      ArrayList<AppGrid.Item> updated=new ArrayList<>(g.items);
      for(int i=0;i<updated.size();i++)if(holdsPackage(updated.get(i).pkg))updated.set(i,AppGrid.Item.gap());
      while(!updated.isEmpty()&&updated.get(updated.size()-1).empty())updated.remove(updated.size()-1);
      if(!updated.equals(g.items))g.setDragOrder(updated);
    }
    Pile lifted=pile;float releaseScale=lifted.getScaleX();reset();
    home.savePages();home.writeDock(nextDock);
    home.homeHistory.flush();
    home.root.announceForAccessibility(batch.size()==1?batch.get(0).name+" placed in Dock":batch.size()+" apps placed in Dock");
    Haptics.drop(lifted);
    if(!motion){home.root.removeView(lifted);restoreTiles();releaseRate();return;}
    landing=lifted;home.handler.postDelayed(releaseRate,350);
    home.root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
      public boolean onPreDraw(){
        home.root.getViewTreeObserver().removeOnPreDrawListener(this);if(landing!=lifted)return true;
        restoreTiles();
        for(int i=0;i<home.dock.getChildCount();i++){
          View cell=home.dock.getChildAt(i);int heldAt=-1;
          for(int j=0;j<batch.size();j++)if(batch.get(j).pkg.equals(cell.getTag())){heldAt=j;break;}
          if(heldAt<0)continue;
          View icon=((android.view.ViewGroup)cell).getChildAt(0);icon.getLocationOnScreen(loc);
          float half=lifted.size*.5f,offset=Math.min(2,heldAt)*dp(3)*releaseScale;
          float x=rawX+(half-grabX)*releaseScale-half+offset,y=rawY+(half-grabY)*releaseScale-half-offset;
          Spring.on(cell,Spring.X).snapQuiet(x-loc[0]);Spring.on(cell,Spring.Y).snapQuiet(y-loc[1]);
          Spring.on(cell,Spring.X).tune(Spring.STANDARD).to(0);Spring.on(cell,Spring.Y).tune(Spring.STANDARD).to(0);settleIcon(icon,releaseScale);
        }
        removeLanding();return true;
      }
    });home.root.invalidate();
  }

  void restoreTiles(){
    for(int i=0;i<home.dock.getChildCount();i++){View cell=home.dock.getChildAt(i);cell.setAlpha(1);Spring.on(cell,Spring.X).snapQuiet(0);Spring.on(cell,Spring.Y).snapQuiet(0);}
    for(AppGrid g:home.grids)for(AppGrid.Tile t:g.tiles){
      AppGrid.cancelPress(t.icon);t.setAlpha(1);Spring.on(t,Spring.X).snapQuiet(0);Spring.on(t,Spring.Y).snapQuiet(0);
    }
  }
  void removeLanding(){if(landing!=null){home.root.removeView(landing);landing=null;}}
  void reset(){
    while(!pickups.isEmpty())pickups.get(pickups.size()-1).cancel();
    primary=-1;
    home.handler.removeCallbacks(turn);home.handler.removeCallbacks(armFolder);home.root.removeCallbacks(refresh);frameQueued=false;
    if(folderReady&&folderTarget!=null)Spring.to(folderTarget.icon,Spring.SCALE,1,Spring.SNAPPY);
    pile=null;held.clear();target=null;slot=-1;secondary=-1;secondTile=null;folderTarget=null;
    dockDownPkg=null;dockDownIcon=null;dockHeld=false;dockHover=false;dockSlot=-1;
    showEdge(0);secondPaging=false;folderReady=false;edge=0;edgeLatched=false;cancelChild=false;
  }
  void clear(){
    releaseRate();
    if(landing!=null){removeLanding();restoreTiles();}
    if(!active())return;
    home.root.removeView(pile);reset();restoreTiles();
    while(home.grids.size()>originalPages&&home.grids.get(home.grids.size()-1).items.isEmpty())home.grids.remove(home.grids.size()-1);
    if(home.pager.count()!=home.grids.size())home.attachPages();
    home.pager.go(originalPage,false);
    home.shapeAfterDrag();
  }

  /** The same lifted artwork stays in root coordinates while the pages slide beneath it. */
  final class Pile extends View {
    final ArrayList<Bitmap> icons=new ArrayList<>();
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final RectF rect=new RectF();final int size,pad,extent;
    long picked;
    Pile(int size){super(home);this.size=size;pad=dp(14);extent=size+pad*2;
      setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){
        o.setRoundRect(pad,pad,pad+size,pad+size,size*.22f);o.setAlpha(.45f);
      }});setElevation(dp(10));setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void add(AppGrid.Item item){icons.add(home.icon(item.pkg,size));picked=SystemClock.uptimeMillis();invalidate();}
    @Override protected void onDraw(Canvas c){
      for(int i=Math.min(2,icons.size()-1);i>=0;i--){
        Bitmap art=icons.get(i);if(art==null)continue;
        int d=dp(3)*i;rect.set(pad+d,pad-d,pad+d+size,pad-d+size);
        paint.setColor(Color.WHITE);c.drawBitmap(art,null,rect,paint);
      }
      if(icons.size()>1){
        float p=Math.min(1,(SystemClock.uptimeMillis()-picked)/140f);
        float radius=dp(10)*(1+.12f*(1-p)),x=pad+size,y=pad;
        paint.setColor(0xff3677dc);c.drawCircle(x,y,radius,paint);
        paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize(dp(12));paint.setTextAlign(Paint.Align.CENTER);paint.setColor(Color.WHITE);
        c.drawText(String.valueOf(icons.size()),x,y-(paint.ascent()+paint.descent())/2,paint);
        if(p<1)postInvalidateOnAnimation();
      }
    }
  }
}
