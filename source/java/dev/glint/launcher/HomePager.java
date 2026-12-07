package dev.glint.launcher;

import android.content.Context;
import android.view.*;
import java.util.ArrayList;

/**
 * Home's pages side by side, moved as one strip: position 0 is the first Home page, 1… the pages after it.
 * On a wide window (tablet, unfolded foldable) it shows a spread: two pages at once, each in its own slot, with the
 * gutter between them on the fold or hinge. Positions stay in page units, so every page keeps its own index and
 * arrangement; a spread rests on an even page. The Today View stays at -1, a full window width away.
 * The page under your finger follows it exactly; a release settles to the nearest page with the release
 * velocity carried into a critically damped spring, the way iPhone's Home pages stop without bouncing.
 * Pages are placed by translation only, so swiping never re-lays out or re-records anything.
 * Touch decisions live in Home's gesture layer; this view only knows positions.
 */
final class HomePager extends ViewGroup {
  interface Listener{void moved(float position);void settled(int page);}
  final ArrayList<View> pages=new ArrayList<>();
  Listener listener;
  float position;          // in pages; may go below 0 (Today View) or past the last page (App Library) while dragging
  int page;                // the page we rest on (or are settling to)
  final Spring spring;
  static final float[] PAGE={0.36f,1f};
  /** Pages shown at once (1, or 2 in a spread), each page's width, where the first slot starts and the distance
   *  from one page to the next (slot width plus gutter). One page: the slot is the whole pager. */
  int span=1,slotWidth,slotLeft,step;

  HomePager(Context c){
    super(c);setClipChildren(false);setClipToPadding(false);
    spring=new Spring(this,0,v->{position=v;apply();},0.0005f).tune(PAGE);
  }

  void setPages(ArrayList<View> next){
    for(View v:pages)if(!next.contains(v))removeView(v);
    pages.clear();
    for(View v:next){if(v.getParent()!=this){if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);addView(v);}pages.add(v);}
    page=normalize(Math.max(0,Math.min(pages.size()-1,page)));
    requestLayout();apply();
  }
  int count(){return pages.size();}
  /** One page's travel in px: the whole window, or slot plus gutter in a spread. Finger math divides by this. */
  float width(){return step();}

  /**
   * Show one page at a time, or a spread of two. {@code left}/{@code width}: the first slot; {@code gutter}: space
   * between the two slots (the hinge sits inside it). Positions are untouched, so nothing moves to another page.
   */
  void spread(int span,int left,int width,int gutter){
    span=Math.max(1,Math.min(2,span));
    boolean changed=span!=this.span||left!=slotLeft||width!=slotWidth||width+gutter!=step;
    this.span=span;slotLeft=left;slotWidth=width;step=width+gutter;
    if(!changed)return;
    page=normalize(page);spring.stop();position=Math.max(-1,Math.min(position<0?position:normalize(Math.round(position)),Math.max(0,lastRest())));
    spring.value=position;spring.target=position;
    requestLayout();apply();
  }
  int slotWidth(){return slotWidth>0?slotWidth:getWidth();}
  /** A spread rests on its left page. */
  int normalize(int p){return span>1&&p>0?p-(p%span):p;}
  int lastRest(){return normalize(Math.max(0,pages.size()-1));}
  /** Which page is on screen in each slot: the page under a point (pager-relative x) at rest. */
  int pageAt(float x){if(span<2)return page;int right=page+1;return x>=slotLeft+step&&right<pages.size()?right:page;}
  boolean shows(int i){return i>=page&&i<page+span;}

  @Override protected void onMeasure(int ws,int hs){
    int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
    if(span<2&&slotWidth<=0){slotLeft=0;slotWidth=w;step=w;}
    for(View p:pages)p.measure(MeasureSpec.makeMeasureSpec(slotWidth(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
    setMeasuredDimension(w,h);
  }
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
    int sw=slotWidth();
    for(View p:pages)p.layout(0,0,sw,b-t);
    apply();
  }

  /** How far the strip has moved, in px: a page step per page, but a whole window toward the Today View. */
  float shift(float pos){return pos>=0?pos*step():pos*getWidth();}
  float step(){return step>0?step:Math.max(1,getWidth());}
  /** The inverse of shift(): the position for a strip moved by {@code px}. */
  float positionFor(float px){return px>=0?px/step():px/Math.max(1,getWidth());}
  /** Where page {@code i} sits now, in pager px. */
  float pageX(int i){return slotLeft+i*step()-shift(position);}

  void apply(){
    float w=getWidth(),sw=slotWidth();
    for(int i=0;i<pages.size();i++){
      View p=pages.get(i);float x=pageX(i);
      p.setTranslationX(x);
      // Only pages that overlap the window draw (a resting page always does).
      boolean onScreen=x<w-0.5f&&x+sw>0.5f;
      p.setVisibility(onScreen||shows(i)?VISIBLE:INVISIBLE);
    }
    if(listener!=null)listener.moved(position);
  }

  /** Finger-driven position, with iOS rubber-banding beyond the allowed range. */
  void drag(float raw,float min,float max){
    spring.stop();
    float p=raw<min?min-rubber(min-raw):raw>max?max+rubber(raw-max):raw;
    position=p;spring.value=p;spring.target=p;apply();
  }
  static float rubber(float x){return 1-1/(x*0.55f+1);}   // in pages: resistance grows with distance, never past one page

  /** Settle on a page, keeping the release velocity (pages per second). */
  void settle(int target,float velocity){
    page=normalize(Math.max(0,Math.min(pages.size()-1,target)));
    spring.tune(PAGE).fling(page,releaseSpeed(page,velocity),()->{if(listener!=null)listener.settled(page);});
  }
  private float releaseSpeed(float target,float velocity){
    float remaining=target-position;
    float toward=velocity*Math.signum(remaining);
    // Carry a flick forward, with less momentum left to shed near the destination.
    return Math.signum(remaining)*Glint.clamp(toward,Math.abs(remaining)*2,Math.abs(remaining)*15);
  }

  /** Settle on a position that isn't a Home page (the Today View at -1). */
  void settleTo(float target,float velocity,Spring.End end){spring.tune(PAGE).fling(target,releaseSpeed(target,velocity),end);}

  void go(int target,boolean animate){
    page=normalize(Math.max(0,Math.min(pages.size()-1,target)));
    if(animate&&getWidth()>0&&StudioMotion.enabled(getContext()))spring.tune(PAGE).to(page,()->{if(listener!=null)listener.settled(page);});
    else{spring.snap(page);if(listener!=null)listener.settled(page);}
  }
  boolean moving(){return spring.running;}
}
