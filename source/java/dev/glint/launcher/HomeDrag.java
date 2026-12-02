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
  AppGrid target;
  AppGrid.Tile secondTile,folderTarget;
  boolean folderReady;
  Pile pile,landing;
  final Runnable showHint=this::showCarryHint;
  void showCarryHint(){if(active()&&held.size()==1)home.feedback.carryHint();}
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
    }else if(!active()&&!finishingTouch&&primary>=0){
      int i=e.findPointerIndex(primary);
      if(i>=0){rawX=e.getRawX(i);rawY=e.getRawY(i);}
      AppGrid g=home.currentGrid();
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)primary=-1;
      if(action==MotionEvent.ACTION_POINTER_DOWN&&g!=null&&g.downTile!=null&&(g.longPressed||g.editing))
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
      start(item,icon,true);search.close();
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
    home.menuMoved();home.setEditing(true);start(tile.item,tile.icon,false);
  }

  void start(AppGrid.Item item,View icon,boolean search){
    removeLanding();originalPage=home.pager.page;originalPages=home.grids.size();
    home.feedback.dismissUndo();held.add(item);fromSearch=search;cancelChild=true;moved=false;
    int size=home.grid.iconPx;
    icon.getLocationOnScreen(loc);
    grabX=Math.max(0,Math.min(size,(downX-loc[0])*size/Math.max(1,icon.getWidth())));
    grabY=Math.max(0,Math.min(size,(downY-loc[1])*size/Math.max(1,icon.getHeight())));
    pile=new Pile(size);pile.add(item);home.root.addView(pile,new FrameLayout.LayoutParams(pile.extent,pile.extent));
    pile.setPivotX(pile.pad+grabX);pile.setPivotY(pile.pad+grabY);
    motion=StudioMotion.enabled(home);requestDragRate();
    if(motion){
      float initial=Math.max(.8f,Math.min(1.12f,icon.getWidth()/(float)size));
      Spring.on(pile,Spring.SCALE).snapQuiet(initial);Spring.to(pile,Spring.SCALE,1.07f,Spring.SNAPPY);
    }
    home.holdArmed=false;home.handler.removeCallbacks(home.holdEmpty);
    Haptics.pick(pile);project();update();
    if(!home.prefs.getBoolean("learned_multi_carry",false))home.handler.postDelayed(showHint,250);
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
      secondTile=tileUnder(secondX,secondY);
    }
    if(secondary>=0){
      int other=e.findPointerIndex(secondary);
      if(other>=0&&Math.hypot(e.getRawX(other)-secondX,e.getRawY(other)-secondY)>ViewConfiguration.get(home).getScaledTouchSlop())secondTile=null;
      if(action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(idx)==secondary){
        if(secondTile!=null&&!held.contains(secondTile.item)){
          home.handler.removeCallbacks(showHint);home.feedback.hideHint();home.feedback.learned();
          held.add(secondTile.item);pile.add(secondTile.item);animatePickup(secondTile);setFolder(null);
          Haptics.tick(pile);project();pile.announceForAccessibility(held.size()+" apps selected");
        }
        secondTile=null;secondary=-1;
      }
    }
    if(action==MotionEvent.ACTION_UP||(action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(idx)==primary)){
      finishingTouch=action==MotionEvent.ACTION_POINTER_UP;
      if((moved||held.size()>1)&&target!=null&&slot>=0&&home.resumed)drop();else clear();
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
    AppGrid g=home.currentGrid();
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
    float left=rawX-rootLoc[0],width=home.root.getWidth();int band=dp(29);
    int dir=moved&&inRows?(left<band?-1:left>width-band?1:0):0;
    if(dir==0)edgeLatched=false;
    if(dir!=edge){
      home.handler.removeCallbacks(turn);edge=dir;
      if(dir!=0&&!edgeLatched)home.handler.postDelayed(turn,390);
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
    if(settled&&!fromSearch&&held.size()==1&&!Folders.is(held.get(0).pkg)&&next>=0&&dir==0){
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
    if(changed||changedFolder)project();
  }

  void onPageMotion(){
    if(active()&&!frameQueued){frameQueued=true;home.root.postOnAnimation(refresh);}
  }
  void turnPage(){
    if(!active()||edge==0)return;
    int next=home.pager.page+edge;if(next<0)return;
    if(next==home.grids.size()){
      if(home.grids.size()>originalPages)return;
      AppGrid g=home.newGrid();g.setEditing(home.editingHome);home.grids.add(g);home.attachPages();
    }
    edgeLatched=true;setFolder(null);target=null;slot=-1;project();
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

  void project(){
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

  void drop(){
    AppGrid dest=target;AppGrid.Item first=held.get(0);
    AppGrid.Item folder=folderReady&&folderTarget!=null?folderTarget.item:null;
    IdentityHashMap<AppGrid.Item,PointF> before=new IdentityHashMap<>();
    for(AppGrid.Tile tile:dest.tiles)if(tile.getAlpha()>.5f&&!tile.item.empty()){
      tile.getLocationOnScreen(loc);before.put(tile.item,new PointF(loc[0],loc[1]));
    }
    ArrayList<AppGrid.Item> batch=new ArrayList<>(held);
    String previous=batch.size()>1?home.feedback.beginEdit():null;
    for(AppGrid g:home.grids){
      ArrayList<AppGrid.Item> updated=order(g,folder!=null);
      if(!g.items.equals(updated))g.setDragOrder(updated);
    }
    Pile lifted=pile;reset();home.fitPages(dest);
    if(folder!=null)home.merge(dest,first,folder);
    else{if(previous!=null)home.dropEmptyPages();home.savePages();}
    if(previous!=null)home.feedback.offer(previous,originalPage,batch.size()+" apps moved");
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
            tile.icon.getLocationOnScreen(loc);
            old=new PointF(rawX-grabX+Math.min(2,i)*dp(3),rawY-grabY-Math.min(2,i)*dp(3));
            Spring.on(tile,Spring.SCALE).snapQuiet(1.07f);Spring.to(tile,Spring.SCALE,1,Spring.SNAPPY);
          }
          if(old!=null){
            Spring.on(tile,Spring.X).snapQuiet(old.x-loc[0]);Spring.on(tile,Spring.Y).snapQuiet(old.y-loc[1]);
            slide(tile,Spring.X,0,true);slide(tile,Spring.Y,0,true);
          }
        }
        removeLanding();return true;
      }
    });
    home.root.invalidate();
  }

  void restoreTiles(){
    for(AppGrid g:home.grids)for(AppGrid.Tile t:g.tiles){
      t.setAlpha(1);Spring.on(t,Spring.X).snapQuiet(0);Spring.on(t,Spring.Y).snapQuiet(0);
    }
  }
  void removeLanding(){if(landing!=null){home.root.removeView(landing);landing=null;}}
  void reset(){
    home.handler.removeCallbacks(showHint);home.feedback.hideHint();
    while(!pickups.isEmpty())pickups.get(pickups.size()-1).cancel();
    primary=-1;
    home.handler.removeCallbacks(turn);home.handler.removeCallbacks(armFolder);home.root.removeCallbacks(refresh);frameQueued=false;
    if(folderReady&&folderTarget!=null)Spring.to(folderTarget.icon,Spring.SCALE,1,Spring.SNAPPY);
    pile=null;held.clear();target=null;slot=-1;secondary=-1;secondTile=null;folderTarget=null;
    folderReady=false;edge=0;edgeLatched=false;cancelChild=false;
  }
  void clear(){
    releaseRate();
    if(landing!=null){removeLanding();restoreTiles();}
    if(!active())return;
    home.root.removeView(pile);reset();restoreTiles();
    while(home.grids.size()>originalPages&&home.grids.get(home.grids.size()-1).items.isEmpty())home.grids.remove(home.grids.size()-1);
    if(home.pager.count()!=home.grids.size())home.attachPages();
    home.pager.go(originalPage,false);
  }

  /** The same lifted artwork stays in root coordinates while the pages slide beneath it. */
  final class Pile extends View {
    final ArrayList<Bitmap> icons=new ArrayList<>();
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final RectF rect=new RectF();final int size,pad,extent;
    long picked;
    Pile(int size){super(home);this.size=size;pad=dp(14);extent=size+pad*2;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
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
