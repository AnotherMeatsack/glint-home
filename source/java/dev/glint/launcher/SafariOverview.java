package dev.glint.launcher;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * The tab overview: a two-column grid of live page snapshots. The current page shrinks into its card when it opens
 * and a card grows back into the page when tapped; cards swipe sideways to close and the rest reflow on springs.
 * The bottom bar holds +, the Private / Tabs switch, and Done.
 */
@SuppressLint("ViewConstructor")
final class SafariOverview extends FrameLayout {
  final SafariActivity a;final float d;final View bg;final BounceScroll scroll;final FrameLayout grid;final LinearLayout bar;final SafariViews.Segmented seg;final TextView empty;final ImageView plus;final TextView done;
  final ArrayList<Cell> cells=new ArrayList<>();int insetTop,insetBottom;boolean showing,busy;
  final SafariViews.Snap flyer;final Spring prog;Rect flyFrom,flyTo;Cell flyCell;boolean opening;

  SafariOverview(SafariActivity a){
    super(a);this.a=a;d=getResources().getDisplayMetrics().density;setClickable(true);setVisibility(GONE);
    bg=new View(a);bg.setBackgroundColor(SafariViews.P.overview);addView(bg,new LayoutParams(-1,-1));
    scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);grid=new FrameLayout(a);scroll.addView(grid,new FrameLayout.LayoutParams(-1,-2));addView(scroll,new LayoutParams(-1,-1));
    empty=SafariViews.text(a,"",15,430,SafariViews.P.label2);empty.setGravity(Gravity.CENTER);empty.setLineSpacing(0,1.2f);empty.setPadding(dp(40),0,dp(40),0);empty.setVisibility(GONE);addView(empty,new LayoutParams(-1,-2,Gravity.CENTER));
    bar=new LinearLayout(a);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(12),dp(8),dp(12),dp(8));
    plus=SafariViews.glyph(a,"plus",SafariViews.P.label,48,22,"New tab",()->a.overviewNewTab());plus.setBackground(circle());plus.setElevation(dp(4));StudioMotion.press(plus,0.9f);
    bar.addView(plus,new LinearLayout.LayoutParams(dp(48),dp(48)));
    seg=new SafariViews.Segmented(a,new String[]{"Private","Tabs"},a.privateMode?0:1,i->a.switchMode(i==0));seg.glass=true;
    // Tap the chosen side again (or hold it) for Tab Groups and Profiles.
    seg.again=i->a.groupMenu(SafariViews.rectIn(seg,a.overlay));seg.setOnLongClickListener(v->{a.groupMenu(SafariViews.rectIn(seg,a.overlay));return true;});
    LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(0,dp(40),1);sl.leftMargin=sl.rightMargin=dp(14);bar.addView(seg,sl);
    done=SafariViews.text(a,"Done",17,620,SafariViews.P.label);done.setGravity(Gravity.CENTER);done.setBackground(SafariViews.round(SafariViews.P.glass,dp(24)));done.setElevation(dp(4));done.setPadding(dp(16),0,dp(16),0);
    done.setOnClickListener(v->a.overviewDone());done.setContentDescription("Done");StudioMotion.press(done,0.92f);bar.addView(done,new LinearLayout.LayoutParams(-2,dp(48)));
    addView(bar,new LayoutParams(-1,-2,Gravity.BOTTOM));
    flyer=new SafariViews.Snap(a);flyer.setVisibility(GONE);flyer.setElevation(dp(10));addView(flyer,new LayoutParams(1,1));
    prog=new Spring(this,0,this::apply,0.0012f).tune(new float[]{0.42f,0.86f});
  }
  int dp(float v){return Math.round(v*d);}
  android.graphics.drawable.GradientDrawable circle(){android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setShape(android.graphics.drawable.GradientDrawable.OVAL);g.setColor(SafariViews.P.glass);g.setStroke(Math.max(1,dp(0.6f)),SafariViews.P.rim);return g;}

  void insets(int top,int bottom){insetTop=top;insetBottom=bottom;bar.setPadding(dp(12),dp(8),dp(12),dp(10)+bottom);scroll.setPadding(0,0,0,0);if(showing)layoutCells(false);}

  // ---------------------------------------------------------------------------------------------------------------
  float cw,ch,titleH,gap,margin,rowGap;
  void metrics(){int W=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;margin=dp(18);gap=dp(16);rowGap=dp(14);titleH=dp(30);cw=(W-2*margin-gap)/2f;ch=cw*1.38f;}
  float cellX(int i){return margin+(i%2)*(cw+gap);}
  float cellY(int i){return insetTop+dp(14)+(i/2)*(ch+titleH+rowGap);}
  int contentHeight(int n){return (int)(cellY(Math.max(0,n-1))+ch+titleH+dp(110)+insetBottom);}

  void build(){
    grid.removeAllViews();cells.clear();metrics();
    for(SafariTab t:a.tabs){Cell c=new Cell(t);cells.add(c);grid.addView(c,new FrameLayout.LayoutParams((int)cw,(int)(ch+titleH)));}
    layoutCells(false);updateChrome();
  }
  void layoutCells(boolean animate){
    metrics();
    for(int i=0;i<cells.size();i++){Cell c=cells.get(i);FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)c.getLayoutParams();float ox=lp.leftMargin+c.getTranslationX(),oy=lp.topMargin+c.getTranslationY();
      lp.width=(int)cw;lp.height=(int)(ch+titleH);lp.leftMargin=(int)cellX(i);lp.topMargin=(int)cellY(i);c.setLayoutParams(lp);
      if(animate&&!c.dragging){c.setTranslationX(ox-lp.leftMargin);c.setTranslationY(oy-lp.topMargin);Spring.to(c,Spring.X,0,new float[]{0.42f,0.86f});Spring.to(c,Spring.Y,0,new float[]{0.42f,0.86f});}}
    ViewGroup.LayoutParams gl=grid.getLayoutParams();gl.height=contentHeight(cells.size());grid.setLayoutParams(gl);
  }
  void updateChrome(){
    int normal=a.privateMode?a.store.loadTabs().size():a.tabs.size();
    String g=a.store.group.isEmpty()&&!a.isWork()?(normal==1?"1 Tab":normal+" Tabs"):a.groupLabel();seg.setLabel(1,g+" ⌄");seg.select(a.privateMode?0:1,false);
    boolean none=a.tabs.isEmpty();empty.setVisibility(none?VISIBLE:GONE);
    empty.setText(a.privateMode?"Private Browsing\n\nPages you open in private tabs aren't saved to History, and their cookies and website data are erased when you close them.":"No Open Tabs\n\nTap + to open a new tab.");
    for(Cell c:cells)c.setActive(c.tab==a.active());
  }

  // ---------------------------------------------------------------------------------------------------------------
  /** Shows the overview; the current page (its snapshot) shrinks into its card. */
  void show(Bitmap current,Rect pageRect,boolean animate){
    showing=true;setVisibility(VISIBLE);build();busy=false;
    int ai=a.tabs.indexOf(a.active());
    // After layout (so the grid can scroll to the current card) and before the first frame is drawn.
    getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){@Override public boolean onPreDraw(){getViewTreeObserver().removeOnPreDrawListener(this);
    {
      metrics();layoutCells(false);
      if(ai>=0){int y=(int)(cellY(ai)-getHeight()/2f+ch/2);scroll.scrollTo(0,Math.max(0,y));}
      if(!animate||ai<0||!StudioMotion.enabled(a)||pageRect==null){prog.snap(1);a.overviewShown();return true;}
      Cell c=cells.get(ai);flyCell=c;c.card.setAlpha(0);
      flyFrom=pageRect;flyTo=cardRect(ai);flyer.set(current,SafariViews.P.bg);flyer.setVisibility(VISIBLE);opening=true;busy=true;
      prog.snapQuiet(0);apply(0);prog.tune(new float[]{0.46f,0.86f}).to(1,()->{busy=false;flyer.setVisibility(GONE);if(flyCell!=null)flyCell.card.setAlpha(1);flyCell=null;a.overviewShown();});
    }return true;}});
  }
  Rect cardRect(int i){int sy=scroll.getScrollY();int x=(int)cellX(i),y=(int)cellY(i)-sy;return new Rect(x,y,x+(int)cw,y+(int)ch);}

  /** Opens a tab: its card grows back into the page. */
  void pick(SafariTab t,Rect pageRect){
    if(busy)return;int i=a.tabs.indexOf(t);if(i<0)return;Cell c=cells.get(i);
    a.overviewWillClose(t);
    if(!StudioMotion.enabled(a)||pageRect==null){hide();return;}
    flyCell=c;c.card.setAlpha(0);flyFrom=pageRect;flyTo=cardRect(i);flyer.set(t.shot,t.blank()?SafariViews.P.grouped:SafariViews.P.bg);flyer.setVisibility(VISIBLE);opening=false;busy=true;
    prog.tune(new float[]{0.42f,0.9f}).to(0,()->{busy=false;hide();});
  }
  void hide(){showing=false;setVisibility(GONE);flyer.setVisibility(GONE);grid.removeAllViews();cells.clear();flyCell=null;prog.snapQuiet(1);a.overviewHidden();}

  /** p: 0 = the page fills the screen, 1 = the grid. */
  void apply(float p){
    float q=Math.max(0,Math.min(1,p));
    bg.setAlpha(q);bar.setAlpha(q);bar.setTranslationY((1-q)*dp(40));
    float s=0.9f+0.1f*q;scroll.setScaleX(s);scroll.setScaleY(s);scroll.setPivotX(getWidth()/2f);scroll.setPivotY(flyTo==null?getHeight()/2f:flyTo.centerY());scroll.setAlpha(q);
    if(flyFrom!=null&&flyTo!=null&&flyer.getVisibility()==VISIBLE){
      float l=flyFrom.left+(flyTo.left-flyFrom.left)*p,t=flyFrom.top+(flyTo.top-flyFrom.top)*p,r=flyFrom.right+(flyTo.right-flyFrom.right)*p,b=flyFrom.bottom+(flyTo.bottom-flyFrom.bottom)*p;
      FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)flyer.getLayoutParams();lp.width=Math.max(1,(int)(r-l));lp.height=Math.max(1,(int)(b-t));lp.leftMargin=0;lp.topMargin=0;flyer.setLayoutParams(lp);
      flyer.setTranslationX(l);flyer.setTranslationY(t);flyer.radius(dp(2)+dp(20)*q);
    }
  }

  void removeTab(SafariTab t){
    for(int i=0;i<cells.size();i++)if(cells.get(i).tab==t){Cell c=cells.remove(i);grid.removeView(c);break;}
    layoutCells(true);updateChrome();
  }

  // ---------------------------------------------------------------------------------------------------------------
  /** One card: snapshot, close button, and favicon + title underneath. Swipe sideways to close. */
  final class Cell extends FrameLayout {
    final SafariTab tab;final SafariViews.Snap card;final View ring;final ImageView close;float downX,downY;boolean dragging,moved,longFired;VelocityTracker vt;
    final Runnable longPress=()->{if(!moved&&!dragging){longFired=true;Spring.to(this,Spring.SCALE,1,Spring.RELEASE);Haptics.pick(this);cellMenu(this);}};
    Cell(SafariTab t){
      super(a);tab=t;setClipChildren(false);
      card=new SafariViews.Snap(a);card.radius(dp(22));card.set(t.shot,t.blank()?SafariViews.P.grouped:SafariViews.P.bg);card.setElevation(dp(3));
      card.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(22));}});
      addView(card,new LayoutParams(-1,(int)ch));
      if(t.shot==null){LinearLayout ph=new LinearLayout(a);ph.setOrientation(LinearLayout.VERTICAL);ph.setGravity(Gravity.CENTER);
        if(!t.blank()){SafariViews.Tile tile=new SafariViews.Tile(a);tile.set(t.url,a.store.icon(t.url));ph.addView(tile,new LinearLayout.LayoutParams(dp(44),dp(44)));}
        else{ImageView g=new ImageView(a);g.setImageDrawable(SafariViews.icon("star",SafariViews.P.label3));ph.addView(g,new LinearLayout.LayoutParams(dp(30),dp(30)));}
        addView(ph,new LayoutParams(-1,(int)ch));ph.setElevation(dp(3.1f));}
      ring=new View(a);android.graphics.drawable.GradientDrawable rg=new android.graphics.drawable.GradientDrawable();rg.setCornerRadius(dp(24));rg.setStroke(dp(3),SafariViews.P.blue);rg.setColor(0);ring.setBackground(rg);ring.setElevation(dp(3.2f));
      LayoutParams rl=new LayoutParams(-1,(int)ch+dp(6));rl.leftMargin=-dp(3);rl.rightMargin=-dp(3);rl.topMargin=-dp(3);addView(ring,rl);ring.setVisibility(GONE);
      close=new ImageView(a);close.setImageDrawable(SafariViews.icon("xmark",0xFFFFFFFF).weight(2.4f));int p=dp(8);close.setPadding(p,p,p,p);
      android.graphics.drawable.GradientDrawable cb=new android.graphics.drawable.GradientDrawable();cb.setShape(android.graphics.drawable.GradientDrawable.OVAL);cb.setColor(0x8C3A3A3C);close.setBackground(cb);close.setElevation(dp(3.3f));
      close.setContentDescription("Close "+t.label());close.setOnClickListener(v->{Haptics.tick(v);closeAnimated(0);});
      LayoutParams cl=new LayoutParams(dp(28),dp(28),Gravity.TOP|Gravity.END);cl.topMargin=dp(8);cl.rightMargin=dp(8);addView(close,cl);
      LinearLayout title=new LinearLayout(a);title.setGravity(Gravity.CENTER);title.setPadding(dp(4),0,dp(4),0);
      if(!t.blank()){SafariViews.Tile ic=new SafariViews.Tile(a);ic.set(t.url,a.store.icon(t.url));LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(dp(16),dp(16));il.rightMargin=dp(6);title.addView(ic,il);}
      TextView tv=SafariViews.text(a,t.label(),12.5f,560,SafariViews.P.label);tv.setSingleLine();tv.setEllipsize(TextUtils.TruncateAt.END);title.addView(tv,new LinearLayout.LayoutParams(-2,-2));
      LayoutParams tl=new LayoutParams(-1,(int)titleH,Gravity.BOTTOM);addView(title,tl);
      setContentDescription(t.label()+(t==a.active()?", current tab":""));
    }
    void setActive(boolean on){ring.setVisibility(on?VISIBLE:GONE);}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();}
      if(e.getActionMasked()==MotionEvent.ACTION_MOVE){float dx=e.getX()-downX,dy=e.getY()-downY;if(Math.abs(dx)>ViewConfiguration.get(a).getScaledTouchSlop()&&Math.abs(dx)>Math.abs(dy)*1.3f)return true;}
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(busy)return true;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getRawX();downY=e.getRawY();moved=false;dragging=false;longFired=false;postDelayed(longPress,ViewConfiguration.getLongPressTimeout());if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);Spring.to(this,Spring.SCALE,0.97f,Spring.PRESS);return true;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);float dx=e.getRawX()-downX,dy=e.getRawY()-downY;int slop=ViewConfiguration.get(a).getScaledTouchSlop();
          if(!moved&&(Math.abs(dx)>slop||Math.abs(dy)>slop)){moved=true;removeCallbacks(longPress);Spring.to(this,Spring.SCALE,1,Spring.RELEASE);if(Math.abs(dx)>Math.abs(dy)){dragging=true;getParent().requestDisallowInterceptTouchEvent(true);}}
          if(dragging){Spring.on(this,Spring.X).snapQuiet(dx);setAlpha(1-Math.min(0.7f,Math.abs(dx)/(getWidth()*1.6f)));}
          return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          removeCallbacks(longPress);Spring.to(this,Spring.SCALE,1,Spring.RELEASE);
          if(dragging){float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}float dx=getTranslationX();dragging=false;
            if(Math.abs(dx)>getWidth()*0.45f||(Math.abs(vx)>700*d&&Math.signum(vx)==Math.signum(dx))){closeAnimated(Math.signum(dx==0?vx:dx));}
            else{Spring.to(this,Spring.X,0,new float[]{0.36f,0.82f});Spring.to(this,Spring.ALPHA,1,Spring.SNAPPY);}
            return true;}
          if(e.getActionMasked()==MotionEvent.ACTION_UP&&!moved&&!longFired){Haptics.tick(this);a.overviewPick(tab);}
          return true;}
      }
      return true;
    }
    void closeAnimated(float dir){
      if(dir==0){Spring.to(this,Spring.SCALE,0.6f,new float[]{0.3f,1f});Spring.on(this,Spring.ALPHA).tune(new float[]{0.22f,1f}).to(0,()->a.closeTab(tab,true));}
      else{float W=SafariOverview.this.getWidth();Spring.on(this,Spring.X).tune(new float[]{0.3f,1f}).to(dir*W,()->a.closeTab(tab,true));Spring.to(this,Spring.ALPHA,0,new float[]{0.3f,1f});}
    }
  }

  void cellMenu(Cell c){
    ArrayList<SafariViews.Item> it=new ArrayList<>();SafariTab t=c.tab;
    if(!t.blank()){it.add(new SafariViews.Item("Copy Link","copy",()->a.copy(t.url)));it.add(new SafariViews.Item("Share…","share",()->a.share(t.url,t.label())));it.add(SafariViews.Item.divider());}
    if(a.tabs.size()>1)it.add(new SafariViews.Item("Close Other Tabs","xmark",()->a.closeOtherTabs(t)).red());
    it.add(new SafariViews.Item("Close Tab","xmark",()->c.closeAnimated(0)).red());
    a.menu(SafariViews.rectIn(c.card,a.overlay),it,false);
  }
}
