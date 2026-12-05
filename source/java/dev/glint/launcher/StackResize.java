package dev.glint.launcher;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Finger-driven stack geometry; app sprites reflow with it, and real layout commits once at rest. */
final class StackResize implements WidgetCorner.Resize {
  final HomeActivity h;
  final ArrayList<Sprite> sprites=new ArrayList<>();
  final ArrayList<ArrayList<AppGrid.Item>> original=new ArrayList<>(),small=new ArrayList<>(),large=new ArrayList<>();
  int generation;Spring spring;boolean active,tracking,below;float rows,startRows;int originalRows,maximum;float destination;
  static final class Sprite {ImageView view;PointF small,large;}
  StackResize(HomeActivity home){h=home;}
  int limit(){return Math.max(2,Math.min(3,h.pager.getHeight()/Math.max(1,h.pitch)-1));}
  public boolean begin(){
    if(h.pitch<=0||h.stackHome<0||h.homeDrag.active()||!h.open.isEmpty()||Math.abs(h.pager.position-h.stackHome)>.02f)return false;
    if(active){spring.stop();tracking=true;startRows=rows;return true;}
    if(!sprites.isEmpty())cleanSprites();generation++;
    originalRows=h.stackRows();maximum=limit();if(maximum<=2&&originalRows==2)return false;
    below=h.prefs.getBoolean("stack_below_apps",false);original.clear();small.clear();large.clear();
    for(AppGrid g:h.grids)original.add(new ArrayList<>(g.items));
    for(ArrayList<AppGrid.Item> page:original){small.add(new ArrayList<>(page));large.add(new ArrayList<>(page));}
    reflow(large,maximum);
    h.homeHistory.flush();rows=startRows=originalRows;destination=rows;
    for(int p=0;p<h.grids.size();p++){
      AppGrid g=h.grids.get(p);
      for(AppGrid.Tile tile:g.tiles){
        if(tile.item.empty()||tile.getWidth()==0||tile.getHeight()==0)continue;
        PointF a=position(small,tile.item,2),b=position(large,tile.item,maximum);
        if(a==null||b==null||Math.min(a.x,b.x)>h.root.getWidth()*1.1f||Math.max(a.x,b.x)+tile.getWidth()<-h.root.getWidth()*.1f)continue;
        AppGrid.cancelPress(tile.icon);Bitmap bitmap=Bitmap.createBitmap(tile.getWidth(),tile.getHeight(),Bitmap.Config.ARGB_8888);tile.draw(new Canvas(bitmap));
        Sprite sprite=new Sprite();sprite.small=a;sprite.large=b;sprite.view=new ImageView(h);sprite.view.setImageBitmap(bitmap);sprite.view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);h.root.addView(sprite.view,new FrameLayout.LayoutParams(tile.getWidth(),tile.getHeight()));sprites.add(sprite);
      }
      g.setVisibility(View.INVISIBLE);
    }
    active=tracking=true;spring=new Spring(h.root,rows,this::apply,.001f).tune(new float[]{.34f,1f});apply(rows);return true;
  }
  void reflow(ArrayList<ArrayList<AppGrid.Item>> pages,int stackRows){
    int total=Math.max(4,h.pager.getHeight()/Math.max(1,h.pitch));
    for(int p=0;p<pages.size();p++){
      ArrayList<AppGrid.Item> list=pages.get(p);int cap=(total-(p==h.stackHome?stackRows:0))*h.grid.columns;
      for(int i=list.size()-1;i>=0&&list.size()>cap;i--)if(list.get(i).empty())list.remove(i);
      if(list.size()<=cap)continue;
      ArrayList<AppGrid.Item> over=new ArrayList<>(list.subList(cap,list.size()));list.subList(cap,list.size()).clear();
      if(p+1==pages.size())pages.add(new ArrayList<>());pages.get(p+1).addAll(0,over);
    }
  }
  PointF position(ArrayList<ArrayList<AppGrid.Item>> pages,AppGrid.Item item,int stackRows){
    int[] root=new int[2],pager=new int[2];h.root.getLocationOnScreen(root);h.pager.getLocationOnScreen(pager);
    for(int p=0;p<pages.size();p++){int at=pages.get(p).indexOf(item);if(at<0)continue;
      int gutter=Glint.dp(h,10),width=h.pager.getWidth()-2*gutter,cell=width/h.grid.columns;
      float x=pager[0]-root[0]+(p-h.pager.position)*h.pager.getWidth()+gutter+(at%h.grid.columns)*cell;
      float y=pager[1]-root[1]+(p==h.stackHome&&!below?stackRows*h.pitch:0)+(at/h.grid.columns)*h.pitch;
      return new PointF(x,y);
    }return null;
  }
  public void drag(float dy){if(!active)return;float next=startRows+(below?-dy:dy)/Math.max(1,h.pitch);spring.snapQuiet(Math.max(2,Math.min(maximum,next)));}
  public void end(float velocity,boolean cancel){if(!active)return;tracking=false;int target=cancel?originalRows:(rows+(below?-velocity:velocity)/Math.max(1,h.pitch)*.06f>=2.5f?maximum:2);settle(target,cancel?0:(below?-velocity:velocity)/Math.max(1,h.pitch));}
  void select(boolean bigger){if(!active&&!begin())return;tracking=false;settle(bigger?maximum:2,0);}
  void settle(int target,float velocity){destination=Math.max(2,Math.min(maximum,target));if(!StudioMotion.enabled(h)){apply(destination);finish();return;}spring.fling(destination,Math.max(-4,Math.min(4,velocity)),this::finish);}
  void apply(float value){
    if(!active)return;rows=Math.max(2,Math.min(maximum,value));float t=maximum==2?0:(rows-2)/(maximum-2);
    int height=Math.round(h.pitch*rows);LinearLayout.LayoutParams frame=(LinearLayout.LayoutParams)h.stackFrame.getLayoutParams();if(frame.height!=height){frame.height=height;h.stackFrame.setLayoutParams(frame);}
    FrameLayout.LayoutParams box=(FrameLayout.LayoutParams)h.stack.getLayoutParams();int widgetHeight=Math.round(h.pitch*(rows-1)+h.grid.iconPx);box.height=widgetHeight;h.stack.setLayoutParams(box);
    if(h.moveStack!=null){h.moveStack.setLayoutParams(new FrameLayout.LayoutParams(box));WidgetCorner corner=(WidgetCorner)((FrameLayout)h.moveStack).getChildAt(1);corner.large=rows>=2.5f;}
    FrameLayout.LayoutParams dots=(FrameLayout.LayoutParams)h.dots.getLayoutParams();dots.height=widgetHeight;h.dots.setLayoutParams(dots);
    for(Sprite sprite:sprites){
      boolean nextPage=Math.abs(sprite.large.x-sprite.small.x)>h.pager.getWidth()*.5f;
      float travel=nextPage?Math.max(0,Math.min(1,t*2)):t;if(nextPage)travel=travel*travel*(3-2*travel);
      float vertical=nextPage?Math.max(0,(t-.5f)*2):t;
      sprite.view.setX(sprite.small.x+(sprite.large.x-sprite.small.x)*travel);sprite.view.setY(sprite.small.y+(sprite.large.y-sprite.small.y)*vertical);
    }
    h.stack.invalidateOutline();
  }
  void finish(){
    if(!active)return;apply(destination);tracking=false;active=false;
    h.prefs.edit().putInt("home_stack_rows",Math.round(destination)).apply();h.sizePages(h.pager.getWidth(),h.pager.getHeight());h.fitPages();h.savePages();h.homeHistory.flush();
    final int finished=generation;
    h.root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){public boolean onPreDraw(){h.root.getViewTreeObserver().removeOnPreDrawListener(this);if(finished==generation&&!active)cleanSprites();return true;}});h.root.invalidate();Haptics.tick(h.stack);
  }
  void finishNow(){if(!active)return;if(tracking)destination=rows>=2.5f?maximum:2;tracking=false;spring.stop();apply(destination);finish();}
  void cancel(){if(!active)return;spring.stop();destination=originalRows;apply(destination);finish();}
  void cleanSprites(){for(Sprite s:sprites){h.root.removeView(s.view);s.view.setImageDrawable(null);}sprites.clear();for(AppGrid g:h.grids){g.setVisibility(View.VISIBLE);g.wake();}h.positionStackBadge();}
}
