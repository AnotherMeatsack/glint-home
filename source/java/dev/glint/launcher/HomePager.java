package dev.glint.launcher;

import android.content.Context;
import android.view.*;
import java.util.ArrayList;

/**
 * Home's pages side by side, moved as one strip: position 0 is the first Home page, 1… the pages after it.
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

  HomePager(Context c){
    super(c);setClipChildren(false);setClipToPadding(false);
    spring=new Spring(this,0,v->{position=v;apply();},0.0005f).tune(PAGE);
  }

  void setPages(ArrayList<View> next){
    for(View v:pages)if(!next.contains(v))removeView(v);
    pages.clear();
    for(View v:next){if(v.getParent()!=this){if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);addView(v);}pages.add(v);}
    page=Math.max(0,Math.min(pages.size()-1,page));
    requestLayout();apply();
  }
  int count(){return pages.size();}
  float width(){return Math.max(1,getWidth());}

  @Override protected void onMeasure(int ws,int hs){
    int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
    for(View p:pages)p.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
    setMeasuredDimension(w,h);
  }
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
    for(View p:pages)p.layout(0,0,r-l,b-t);
    apply();
  }

  void apply(){
    float w=getWidth();
    for(int i=0;i<pages.size();i++){
      View p=pages.get(i);float d=i-position;
      p.setTranslationX(d*w);
      // Pages more than one away never draw.
      p.setVisibility(Math.abs(d)<1f-1e-3f||i==page?VISIBLE:INVISIBLE);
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
    page=Math.max(0,Math.min(pages.size()-1,target));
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
    page=Math.max(0,Math.min(pages.size()-1,target));
    if(animate&&getWidth()>0&&StudioMotion.enabled(getContext()))spring.tune(PAGE).to(page,()->{if(listener!=null)listener.settled(page);});
    else{spring.snap(page);if(listener!=null)listener.settled(page);}
  }
  boolean moving(){return spring.running;}
}
