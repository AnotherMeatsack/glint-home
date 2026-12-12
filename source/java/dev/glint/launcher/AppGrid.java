package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * Home app grid with direct-manipulation editing: hold to see actions, keep holding and move to pick up,
 * drag to reorder while neighbours make room, tap − to remove. Icons wiggle while editing (unless Reduced Motion).
 */
final class AppGrid extends ViewGroup {
  interface Host{
    /** True while Home is still settling (coming back from an app, arriving on unlock): new badges start hidden. */
    default boolean badgesHeld(){return false;}
    Bitmap icon(String pkg,int px);
    /** Folders are live glass on Home: their tile draws only the apps inside, over glass. */
    default boolean glassTile(String pkg){return false;}
    default Bitmap tileIcon(String pkg,int px){return icon(pkg,px);}
    void open(Item item,View tile);
    void menu(Item item,int index,View tile);       // hold without moving
    void menuMoved();                                 // finger moved after the menu appeared: close it
    void editing(boolean on);
    void removeItem(Item item);
    void lift(AppGrid grid,Tile tile);
    void merge(AppGrid grid,Item dragged,Item onto); // dropped onto another icon (or a folder): make or fill a folder
  }
  /** An app on Home, or an empty spot you've left on purpose (package ""): icons can sit anywhere, like iOS 18. */
  static final class Item{final String name,pkg;Item(String n,String p){name=n;pkg=p;}boolean empty(){return pkg.isEmpty();}static Item gap(){return new Item("","");}}

  final Host host;final ArrayList<Item> items=new ArrayList<>();final ArrayList<Tile> tiles=new ArrayList<>();
  int columns=4,rowPitch,iconPx,maxRows=Integer.MAX_VALUE;boolean editing,wiggling,labels=true;
  int slop;float downX,downY,downRawX,downRawY;Tile downTile;boolean longPressed;
  final Runnable longPress=this::onLongPress;
  long wiggleStart;

  AppGrid(Context c,Host host){
    super(c);this.host=host;setClipChildren(false);setClipToPadding(false);
    slop=ViewConfiguration.get(c).getScaledTouchSlop();
    rowPitch=Glint.dp(c,92);iconPx=Glint.dp(c,60);
  }

  /** Icon size and whether names show: from the appearance setting, and smaller when rows are tight. */
  void setIconSize(int px,boolean showLabels){
    if(px<=0||(px==iconPx&&showLabels==labels))return;
    iconPx=px;labels=showLabels;
    if(!items.isEmpty())setItems(new ArrayList<>(items));   // tiles draw their artwork at this size
  }

  void setItems(ArrayList<Item> next){
    items.clear();items.addAll(next);
    removeAllViews();tiles.clear();
    for(Item it:items){Tile t=new Tile(getContext(),it);tiles.add(t);addView(t);}
    setClipChildren(true);setClipChildren(false);   // re-applies "don't clip" to the newly added tiles' render nodes
    if(editing)for(Tile t:tiles)t.badge(true,false);
    requestLayout();
  }

  /** Keep the live icons, badges and text layouts when a drop only changes their slots. */
  void setDragOrder(ArrayList<Item> next){
    java.util.IdentityHashMap<Item,Tile> existing=new java.util.IdentityHashMap<>();
    for(Tile tile:tiles)existing.put(tile.item,tile);
    ArrayList<Tile> ordered=new ArrayList<>(next.size());
    for(Item item:next){
      Tile tile=existing.remove(item);
      if(tile==null){
        tile=new Tile(getContext(),item);addView(tile);
        if(editing&&!item.empty())tile.badge(true,false);
      }
      ordered.add(tile);
    }
    for(Tile tile:existing.values())removeView(tile);
    for(Tile tile:ordered)bringChildToFront(tile);
    tiles.clear();tiles.addAll(ordered);
    items.clear();items.addAll(next);before.clear();requestLayout();
  }

  int rows(){return (items.size()+columns-1)/columns;}
  int capacity(){return maxRows==Integer.MAX_VALUE?Integer.MAX_VALUE:maxRows*columns;}

  @Override protected void onMeasure(int ws,int hs){
    int w=MeasureSpec.getSize(ws);int cell=w/columns;
    for(Tile t:tiles){t.place();t.measure(MeasureSpec.makeMeasureSpec(cell,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(rowPitch,MeasureSpec.EXACTLY));}
    int h=MeasureSpec.getMode(hs)==MeasureSpec.EXACTLY?MeasureSpec.getSize(hs):Math.max(1,rows())*rowPitch;
    setMeasuredDimension(w,h);
  }

  final java.util.HashMap<Tile,PointF> before=new java.util.HashMap<>();
  void capture(){before.clear();for(Tile t:tiles)before.put(t,new PointF(t.getLeft()+t.getTranslationX(),t.getTop()+t.getTranslationY()));}

  @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
    int cell=(r-l)/columns;
    for(int i=0;i<tiles.size();i++){
      Tile tile=tiles.get(i);int x=(i%columns)*cell,y=(i/columns)*rowPitch;
      tile.layout(x,y,x+cell,y+rowPitch);
      // A full page shows only what fits; an icon bumped past the end waits hidden until it moves to the next page.
      tile.setVisibility(!tile.item.empty()&&i<capacity()?VISIBLE:INVISIBLE);
      PointF old=before.get(tile);
      if(old!=null){
        float dx=old.x-x,dy=old.y-y;
        if(Math.abs(dx)>0.5f||Math.abs(dy)>0.5f){
          Spring.on(tile,Spring.X).snap(dx);Spring.on(tile,Spring.Y).snap(dy);
          Spring.to(tile,Spring.X,0,Spring.STANDARD);Spring.to(tile,Spring.Y,0,Spring.STANDARD);
        }
      }
    }
    before.clear();
  }

  int slotAt(float x,float y,int width){
    int cell=Math.max(1,width/columns);
    int col=Math.max(0,Math.min(columns-1,(int)(x/cell)));
    int row=Math.max(0,(int)(y/rowPitch));
    // Any spot on the page, filled or not.
    int last=capacity()==Integer.MAX_VALUE?items.size()-1:capacity()-1;
    return Math.max(0,Math.min(last,row*columns+col));
  }
  Tile tileAt(float x,float y){
    for(Tile t:tiles){if(t.item.empty())continue;if(x>=t.getLeft()&&x<t.getRight()&&y>=t.getTop()&&y<t.getBottom())return t;}
    return null;
  }

  // ---------------- touch ----------------

  boolean editingAtDown;
  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:
        editingAtDown=editing;downX=e.getX();downY=e.getY();downRawX=e.getRawX();downRawY=e.getRawY();
        downTile=tileAt(downX,downY);longPressed=false;
        if(editing&&downTile!=null&&downTile.hitBadge(downX-downTile.getLeft(),downY-downTile.getTop()))downTile=null;
        if(downTile!=null&&!downTile.hitIcon(downX-downTile.getLeft(),downY-downTile.getTop()))downTile=null;
        if(downTile!=null)postDelayed(longPress,ViewConfiguration.getLongPressTimeout());
        break;
      case MotionEvent.ACTION_MOVE:
        if(movedFar(e)){
          removeCallbacks(longPress);
          if(downTile!=null&&longPressed){host.lift(this,downTile);return true;}
        }
        break;
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
        removeCallbacks(longPress);downTile=null;
        boolean held=longPressed;longPressed=false;return held;
    }
    return false;
  }

  boolean movedFar(MotionEvent e){return Math.hypot(e.getRawX()-downRawX,e.getRawY()-downRawY)>slop;}

  void onLongPress(){
    if(downTile==null)return;
    if(editing){getParent().requestDisallowInterceptTouchEvent(true);host.lift(this,downTile);return;}
    int index=tiles.indexOf(downTile);if(index<0)return;
    longPressed=true;getParent().requestDisallowInterceptTouchEvent(true);
    Haptics.pick(downTile);host.menu(downTile.item,index,downTile.icon);
  }

  @Override public boolean onTouchEvent(MotionEvent e){
    if(e.getActionMasked()==MotionEvent.ACTION_UP&&editingAtDown&&editing&&downTile==null&&!movedFar(e))setEditing(false);
    return true;
  }

  void setEditing(boolean on){
    if(editing==on)return;editing=on;
    for(Tile t:tiles){cancelPress(t.icon);if(!t.item.empty())t.badge(on,true);t.icon.setVisibility(VISIBLE);t.count.setVisibility(!on&&t.shownCount>0?VISIBLE:INVISIBLE);}
    host.editing(on);
    if(on&&StudioMotion.enabled(getContext())){wiggleStart=System.nanoTime();wake();}
    else for(Tile t:tiles)Spring.to(t,Spring.ROT,0,Spring.SNAPPY);
  }
  /** Starts the wiggle if this page is editing and can be seen (pages scrolled into view call this). */
  void wake(){if(editing&&!wiggling&&StudioMotion.enabled(getContext())){wiggling=true;postOnAnimation(wiggle);}}

  final Runnable wiggle=new Runnable(){public void run(){
    if(!editing||!isShown()||getWindowVisibility()!=VISIBLE){wiggling=false;if(!editing)for(Tile t:tiles)t.setRotation(0);return;}
    double s=(System.nanoTime()-wiggleStart)/1e9;
    for(int i=0;i<tiles.size();i++){Tile t=tiles.get(i);double phase=(i*1.7)%(Math.PI*2);t.setRotation((float)(1.6*Math.sin(s*2*Math.PI*2.4+phase)));}
    postOnAnimation(this);
  }};

  /** Removes a tile at once from the model (so no second tap can hit a stale index), then animates it away. */
  boolean removeTile(Tile t){
    int index=tiles.indexOf(t);if(index<0)return false;
    capture();tiles.remove(index);items.remove(index);t.setEnabled(false);t.setClickable(false);
    requestLayout();
    t.animate().scaleX(0.2f).scaleY(0.2f).alpha(0).setDuration(StudioMotion.enabled(getContext())?180:0).withEndAction(()->removeView(t)).start();
    return true;
  }
  Tile tileFor(Item item){for(Tile t:tiles)if(t.item==item)return t;return null;}

  /** iPhone's press: the icon darkens at once (no shrinking) and brightens back over a moment when you let go. */
  static void press(android.widget.ImageView icon,boolean down){
    Object prev=icon.getTag(R.id.rose_slot);if(prev instanceof android.animation.ValueAnimator)((android.animation.ValueAnimator)prev).cancel();
    if(down){shade(icon,0x5C);return;}
    if(!shaded(icon))return;
    android.animation.ValueAnimator va=android.animation.ValueAnimator.ofInt(0x5C,0).setDuration(220);
    va.addUpdateListener(an->shade(icon,(int)an.getAnimatedValue()));
    icon.setTag(R.id.rose_slot,va);va.start();
  }
  static void cancelPress(android.widget.ImageView icon){
    Object previous=icon.getTag(R.id.rose_slot);if(previous instanceof android.animation.ValueAnimator)((android.animation.ValueAnimator)previous).cancel();
    icon.setTag(R.id.rose_slot,null);shade(icon,0);
  }
  /** The pressed darkening: over an app's artwork, or over a glass folder's whole plate. */
  static void shade(android.widget.ImageView icon,int alpha){
    if(icon instanceof IconView&&((IconView)icon).glass){((IconView)icon).shade(alpha);return;}
    if(alpha<=0)icon.clearColorFilter();else icon.setColorFilter(new android.graphics.PorterDuffColorFilter(alpha<<24,android.graphics.PorterDuff.Mode.SRC_ATOP));
  }
  static boolean shaded(android.widget.ImageView icon){return icon instanceof IconView&&((IconView)icon).glass?((IconView)icon).shade>0:icon.getColorFilter()!=null;}
  /** The badge is part of the icon: it shrinks with it when pressed, about the icon's centre, as on iPhone. */
  static void pressWith(View badge,View icon,float to){
    if(badge.getVisibility()!=VISIBLE)return;
    badge.setPivotX(icon.getLeft()+icon.getWidth()/2f-badge.getLeft());badge.setPivotY(icon.getTop()+icon.getHeight()/2f-badge.getTop());
    Spring.on(badge,Spring.SCALE).tune(to<1?Spring.PRESS:Spring.RELEASE).to(to);
  }
  /** Opening an app: the badge fades with the icon instead of floating over the opening window, and is back by the time you return. */
  static void hideForLaunch(View badge){
    if(badge.getVisibility()!=VISIBLE)return;
    badge.animate().alpha(0).setDuration(90).withEndAction(()->{badge.setScaleX(1);badge.setScaleY(1);}).start();   // Home's arrival brings it back once the icon lands
  }
  /** The red count badge, shared by Home's icons and the dock. */
  static TextView countBadge(Context c){
    TextView t=Glint.numerals(Glint.text(c,"",12,640,0xFFFFFFFF));t.setGravity(Gravity.CENTER);t.setMinWidth(Glint.dp(c,22));t.setPadding(Glint.dp(c,6),0,Glint.dp(c,6),0);
    android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(0xFFFF3B30);g.setCornerRadius(Glint.dp(c,11));t.setBackground(g);
    // No elevation: the badge must follow the icon's fade and zoom on the way Home.
    t.setVisibility(INVISIBLE);
    t.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    return t;
  }

  // ---------------- tile ----------------

  final class Tile extends FrameLayout {
    final Item item;final IconView icon;final TextView label;final View badge;final TextView count;int shownCount;
    Tile(Context c,Item it){
      super(c);item=it;setClipChildren(false);
      icon=new IconView(c);
      icon.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setPath(Squircle.icon(v.getWidth()));o.setAlpha(0.5f);}});
      if(!it.empty()){PenHover.mark(icon);if(host.glassTile(it.pkg)){icon.setImageBitmap(host.tileIcon(it.pkg,iconPx));Squircle.glassFolder(icon,iconPx);}else icon.setImageBitmap(host.icon(it.pkg,iconPx));}
      // Resting icons use IconView's baked shadow; a live shadow appears only while an icon is lifted.
      LayoutParams ip=new LayoutParams(iconPx,iconPx,Gravity.CENTER_HORIZONTAL|Gravity.TOP);addView(icon,ip);
      label=Glint.text(c,it.name,11.5f,520,Glint.INK);label.setMaxLines(1);label.setEllipsize(TextUtils.TruncateAt.END);label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);label.setGravity(Gravity.CENTER_HORIZONTAL);
      label.setShadowLayer(Glint.dp(c,3),0,Glint.dp(c,0.5f),0x80000000);
      LayoutParams lp=new LayoutParams(-1,Glint.dp(c,16),Gravity.TOP);lp.leftMargin=lp.rightMargin=Glint.dp(c,2);addView(label,lp);
      badge=new View(c){final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override protected void onDraw(Canvas cv){float r=getWidth()/2f;p.setColor(0xF2E9E9EE);cv.drawCircle(r,r,r,p);p.setColor(0x33000000);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Glint.dp(c,0.8f));cv.drawCircle(r,r,r-1,p);p.setStyle(Paint.Style.FILL);p.setColor(0xFF1C1C1E);float w=r*0.9f,h=Math.max(2,r*0.18f);cv.drawRoundRect(r-w/2,r-h/2,r+w/2,r+h/2,h/2,h/2,p);}};
      LayoutParams bp=new LayoutParams(Glint.dp(c,24),Glint.dp(c,24),Gravity.TOP|Gravity.CENTER_HORIZONTAL);bp.leftMargin=-(iconPx/2)-Glint.dp(c,2);
      addView(badge,bp);badge.setScaleX(0);badge.setScaleY(0);badge.setVisibility(INVISIBLE);
      // iPhone's spot: the badge's centre sits just inside the icon's top-right corner, so it overlaps the corner.
      count=countBadge(c);LayoutParams cp=new LayoutParams(-2,Glint.dp(c,22),Gravity.TOP|Gravity.CENTER_HORIZONTAL);cp.leftMargin=iconPx/2-Glint.dp(c,5);addView(count,cp);if(host.badgesHeld())count.setAlpha(0);
      badge.setContentDescription("Remove "+it.name+" from Home");
      badge.setOnClickListener(v->{if(!tiles.contains(this))return;Haptics.confirm(v);host.removeItem(item);});
      setContentDescription(it.name);
      if(it.empty()){setClickable(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
      else setOnClickListener(v->{if(!editing){hideForLaunch(count);host.open(item,icon);}});
      setOnTouchListener((v,e)->{
        int a=e.getActionMasked();
        if(a==MotionEvent.ACTION_CANCEL){cancelPress(icon);return false;}
        if(a==MotionEvent.ACTION_UP){if(editing||!StudioMotion.enabled(v.getContext()))cancelPress(icon);else press(icon,false);return false;}
        if(a==MotionEvent.ACTION_DOWN&&!editing&&StudioMotion.enabled(v.getContext()))press(icon,true);
        return false;});
    }
    /** Icon and label sit centred in the row, so rows spread to fill a page keep the same rhythm. */
    void place(){
      label.setVisibility(labels?VISIBLE:GONE);
      int labelHeight=!labels?0:Math.max(Glint.dp(getContext(),16),label.getLineHeight()+label.getCompoundPaddingTop()+label.getCompoundPaddingBottom());
      int gap=!labels?0:Math.min(Glint.dp(getContext(),9),Math.max(0,rowPitch-iconPx-labelHeight));
      int top=Math.max(0,(rowPitch-iconPx-labelHeight-gap)/2);
      LayoutParams ip=(LayoutParams)icon.getLayoutParams();LayoutParams lp=(LayoutParams)label.getLayoutParams();LayoutParams bp=(LayoutParams)badge.getLayoutParams();
      lp.height=labelHeight;
      ip.topMargin=top;lp.topMargin=top+iconPx+gap;bp.topMargin=top-Glint.dp(getContext(),7);
      ((LayoutParams)count.getLayoutParams()).topMargin=top-Glint.dp(getContext(),6);
    }
    /** iPhone's red badge: how many notifications this app has waiting. It pops when the count goes up. */
    void setCount(int n){
      if(n==shownCount)return;boolean up=n>shownCount;shownCount=n;
      count.setText(n>99?"99+":String.valueOf(n));count.setVisibility(n>0&&!editing?VISIBLE:INVISIBLE);
      if(n>0&&up&&isShown()&&StudioMotion.enabled(getContext())){Spring s=Spring.on(count,Spring.SCALE);s.snapQuiet(0.4f);s.tune(new float[]{0.4f,0.55f}).to(1);}
    }
    /** Grabbing requires the artwork, rather than the whole row-sized tile. Taps keep their larger target. */
    boolean hitIcon(float x,float y){Rect r=new Rect();icon.getHitRect(r);int pad=Glint.dp(getContext(),8);r.inset(-pad,-pad);return r.contains((int)x,(int)y);}
    boolean hitBadge(float x,float y){if(!editing)return false;Rect r=new Rect();badge.getHitRect(r);r.inset(-Glint.dp(getContext(),10),-Glint.dp(getContext(),10));return r.contains((int)x,(int)y);}
    void badge(boolean on,boolean animate){
      Spring scale=Spring.on(badge,Spring.SCALE);
      badge.setVisibility(on?VISIBLE:INVISIBLE);
      if(on&&animate&&StudioMotion.enabled(getContext()))scale.tune(Spring.EXPRESSIVE).to(1);
      else scale.snap(on?1:0);
    }
  }
}
