package dev.glint.launcher;

import android.content.ClipData;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.function.BiConsumer;

/** A miniature of each app layout. Hidden pages retain their positions and folder references. */
final class PageOverview extends Overlay {
  static final class Page {
    final ArrayList<HomePins.Pin> apps;
    boolean visible,stack;
    Bitmap preview;
    Page(ArrayList<HomePins.Pin> apps,boolean visible){this.apps=apps;this.visible=visible;}
  }

  final HomeActivity h;
  final HomePages store;
  final ArrayList<Page> pages=new ArrayList<>();
  final ArrayList<Mini> minis=new ArrayList<>();
  final LinearLayout content,body;
  final ScrollView scroll;
  final View scrim;
  final Paint flightPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  final RectF full=new RectF(),destination=new RectF(),flight=new RectF();
  final Rect pixelBounds=new Rect();
  Mini selected;
  Page entryPage;
  boolean positionSelected=true;
  PageOverview(HomeActivity h){
    super(h);this.h=h;store=new HomePages(h);recede=0;dim=0;setClipChildren(false);
    scrim=new View(h);scrim.setBackgroundColor(0x40000000);scrim.setOnClickListener(v->returnToEntry());
    scrim.setContentDescription("Close Home pages");addView(scrim,new LayoutParams(-1,-1));
    body=new LinearLayout(h);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(18),dp(12),dp(18),dp(12));
    LinearLayout toolbar=new LinearLayout(h);toolbar.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
    ImageView add=new ImageView(h);add.setImageDrawable(Glyphs.make(h,"plus",Glint.INK));add.setPadding(dp(12),dp(12),dp(12),dp(12));
    add.setBackground(Glint.glass(h,24,0x24FFFFFF));add.setContentDescription("Add page");add.setOnClickListener(v->add());StudioMotion.press(add,.94f);
    toolbar.addView(add,new LinearLayout.LayoutParams(dp(48),dp(48)));
    body.addView(toolbar);
    scroll=new BounceScroll(h);scroll.setVerticalScrollBarEnabled(false);scroll.setClipChildren(false);scroll.setClipToPadding(false);
    content=new LinearLayout(h);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(8),dp(12),dp(8),dp(24));scroll.addView(content);
    body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));addView(body,new LayoutParams(-1,-1));
    setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars());body.setPadding(dp(18)+bars.left,dp(12)+bars.top,dp(18)+bars.right,dp(12)+bars.bottom);return in;});
    read();for(Page page:pages)if(page.visible&&shownIndex(page)==h.pager.page)entryPage=page;render();
  }

  @Override float[] openPreset(){return Spring.PAGE_SETTLE;}
  @Override float[] closePreset(){return Spring.PAGE_SETTLE;}
  @Override void apply(float value){
    float q=Glint.clamp(value,0,1);
    if(body==null)return;
    scrim.setAlpha(q);body.setAlpha(q);
    boolean moving=StudioMotion.enabled(h)&&q<.999f;
    for(Mini mini:minis){
      mini.setAlpha(mini.page.visible?1:.5f);
      boolean hidden=mini==selected&&moving;
      // A parent invalidation does not re-record a child's cached render node.
      if(mini.flightHidden!=hidden){mini.flightHidden=hidden;mini.invalidate();}
    }
    invalidate();
  }
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
    super.onLayout(changed,l,t,r,b);
    if(positionSelected&&selected!=null){
      Rect bounds=new Rect();selected.getDrawingRect(bounds);content.offsetDescendantRectToMyCoords(selected,bounds);
      if(bounds.bottom>scroll.getHeight())scroll.scrollTo(0,Math.max(0,bounds.top-dp(8)));
      positionSelected=false;
    }
    apply(p);
  }
  void followPinch(float amount){progress.snapQuiet(Glint.clamp(amount,0,1));}
  void releasePinch(boolean cancel){if(!cancel&&p>.28f)progress.tune(openPreset()).to(1);else close();}
  @Override protected void dispatchDraw(Canvas c){
    super.dispatchDraw(c);
    float q=Glint.clamp(p,0,1);
    if(q>=.999f||selected==null||selected.preview==null||!StudioMotion.enabled(h))return;
    selected.getDrawingRect(pixelBounds);offsetDescendantRectToMyCoords(selected,pixelBounds);destination.set(pixelBounds);
    View source=h.pager.pages.get(h.pager.page);source.getDrawingRect(pixelBounds);h.root.offsetDescendantRectToMyCoords(source,pixelBounds);
    full.set(pixelBounds);full.offset(-getLeft(),-getTop());
    flight.set(full.left+(destination.left-full.left)*q,full.top+(destination.top-full.top)*q,
        full.right+(destination.right-full.right)*q,full.bottom+(destination.bottom-full.bottom)*q);
    c.drawBitmap(selected.preview,null,flight,flightPaint);
  }

  int shownIndex(Page page){int index=0;for(Page other:pages){if(other==page)return index;if(other.visible)index++;}return 0;}
  void openPage(Page page){
    if(!page.visible){options(page);return;}
    h.pager.go(shownIndex(page),false);
    for(Mini mini:minis)if(mini.page==page)selected=mini;
    finishEditing=true;close();
  }

  float spreadSpan;
  boolean spreading,swallowSpread,finishEditing;
  int spreadOriginalPage;
  Mini spreadOriginal;
  boolean blankDown;float blankX,blankY;
  void returnToEntry(){if(entryPage!=null&&entryPage.visible)openPage(entryPage);else close();}
  boolean hitControl(View view,float x,float y){
    if(view.getVisibility()!=VISIBLE||x<0||y<0||x>=view.getWidth()||y>=view.getHeight())return false;
    if(view.isClickable()||view.isLongClickable())return true;
    if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View child=group.getChildAt(i);if(hitControl(child,x+view.getScrollX()-child.getLeft(),y+view.getScrollY()-child.getTop()))return true;}}
    return false;
  }
  @Override void close(){
    if(!closing&&finishEditing){Runnable previous=onClosed;onClosed=()->{h.setEditing(false);if(previous!=null)previous.run();};}
    super.close();
  }
  @Override public boolean dispatchTouchEvent(MotionEvent e){
    int action=e.getActionMasked();
    if(action==MotionEvent.ACTION_DOWN){spreadSpan=0;spreading=false;swallowSpread=false;blankX=e.getX();blankY=e.getY();blankDown=!hitControl(body,blankX-body.getLeft(),blankY-body.getTop());}
    if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_CANCEL)blankDown=false;
    if(action==MotionEvent.ACTION_UP&&blankDown&&!closing&&Math.hypot(e.getX()-blankX,e.getY()-blankY)<ViewConfiguration.get(h).getScaledTouchSlop()){
      MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();blankDown=false;returnToEntry();return true;
    }
    if(closing)return super.dispatchTouchEvent(e);
    if(action==MotionEvent.ACTION_POINTER_DOWN&&e.getPointerCount()==2&&!swallowSpread){
      spreadSpan=span(e);spreadOriginal=selected;spreadOriginalPage=h.pager.page;
    }
    if(e.getPointerCount()==2&&action==MotionEvent.ACTION_MOVE&&spreadSpan>0&&!swallowSpread){
      float distance=span(e)-spreadSpan;
      if(!spreading&&distance>dp(10)){
        MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();
        float x=(e.getX(0)+e.getX(1))/2,y=(e.getY(0)+e.getY(1))/2,best=Float.MAX_VALUE;
        for(Mini mini:minis)if(mini.page.visible){
          mini.getDrawingRect(pixelBounds);offsetDescendantRectToMyCoords(mini,pixelBounds);
          float d=(pixelBounds.centerX()-x)*(pixelBounds.centerX()-x)+(pixelBounds.centerY()-y)*(pixelBounds.centerY()-y);
          if(d<best){best=d;selected=mini;}
        }
        if(selected!=null)h.pager.go(shownIndex(selected.page),false);
        spreading=true;progress.stop();
      }
      if(spreading){followPinch(1-distance/Math.max(dp(70),spreadSpan*.6f));return true;}
    }
    if(spreading&&(action==MotionEvent.ACTION_POINTER_UP||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||e.getPointerCount()>2)){
      boolean commit=action!=MotionEvent.ACTION_CANCEL&&e.getPointerCount()<=2&&p<.72f;
      spreading=false;swallowSpread=true;
      if(commit){finishEditing=true;close();}
      else{h.pager.go(spreadOriginalPage,false);selected=spreadOriginal;progress.tune(openPreset()).to(1);}
      return true;
    }
    if(action==MotionEvent.ACTION_POINTER_UP)spreadSpan=0;
    if(spreading||swallowSpread)return true;
    return super.dispatchTouchEvent(e);
  }
  @Override public boolean onTouchEvent(MotionEvent e){
    if(e.getActionMasked()==MotionEvent.ACTION_UP&&Math.hypot(e.getX()-tapX,e.getY()-tapY)<ViewConfiguration.get(h).getScaledTouchSlop()){
      if(entryPage!=null&&entryPage.visible)openPage(entryPage);else close();
    }
    return true;
  }
  static float span(MotionEvent e){return (float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));}

  void read(){
    pages.clear();
    for(ArrayList<HomePins.Pin> apps:store.read())pages.add(new Page(apps,true));
    if(h.stackHome>=0&&h.stackHome<pages.size())pages.get(h.stackHome).stack=true;
    try{
      JSONArray hidden=new JSONArray(h.prefs.getString(HomePages.HIDDEN,"[]"));
      for(int i=0;i<hidden.length();i++){
        JSONObject entry=hidden.getJSONObject(i);JSONArray apps=entry.getJSONArray("apps");
        ArrayList<HomePins.Pin> pins=new ArrayList<>();
        for(int k=0;k<apps.length();k++){
          JSONObject pin=apps.getJSONObject(k);pins.add(new HomePins.Pin(pin.getString("name"),pin.getString("package")));
        }
        Page page=new Page(pins,false);page.stack=entry.optBoolean("stack");
        pages.add(Math.min(pages.size(),entry.getInt("at")),page);
      }
    }catch(JSONException invalid){throw new IllegalStateException(invalid);}
  }

  int visibleCount(){int count=0;for(Page page:pages)if(page.visible)count++;return count;}

  void persist(){
    ArrayList<ArrayList<HomePins.Pin>> shown=new ArrayList<>();JSONArray hidden=new JSONArray();
    if(pages.stream().noneMatch(page->page.stack))pages.stream().filter(page->page.visible).findFirst().get().stack=true;
    int stackPage=-1;
    try{
      for(int i=0;i<pages.size();i++){
        Page page=pages.get(i);
        if(page.visible){if(page.stack)stackPage=shown.size();shown.add(page.apps); }
        else hidden.put(new JSONObject().put("at",i).put("stack",page.stack).put("apps",HomePins.encode(page.apps)));
      }
    }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    h.homeHistory.flush();store.write(shown,hidden,stackPage);h.loadPages();h.homeHistory.flush();
    if(entryPage!=null&&entryPage.visible)h.pager.go(shownIndex(entryPage),false);
    // Keep each page's captured artwork while the live page holders are being laid out again.
    render();
  }

  void toggle(Page page){
    if(page.visible&&visibleCount()==1){h.toast("Keep one Home page visible");return;}
    page.visible=!page.visible;persist();
  }
  void move(Page from,Page to){
    int target=pages.indexOf(to);
    if(from==to||target<0||!pages.remove(from))return;
    pages.add(target,from);persist();
  }
  void add(){
    if(pages.size()>=100){h.toast("Home has reached 100 pages");return;}
    // A deliberate empty slot survives cleanup of transient drag-created pages.
    ArrayList<HomePins.Pin> pins=new ArrayList<>();pins.add(new HomePins.Pin("",""));
    pages.add(new Page(pins,true));persist();scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
  }
  int dp(float v){return Glint.dp(h,v);}
  void render(){
    content.removeAllViews();minis.clear();selected=null;
    int columns=pages.size()<=4?2:3;
    LinearLayout row=null;
    for(int i=0;i<pages.size();i++){
      if(i%columns==0){row=new LinearLayout(h);content.addView(row);}
      Page page=pages.get(i);LinearLayout tile=new LinearLayout(h);tile.setOrientation(LinearLayout.VERTICAL);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),dp(6),dp(3),0);row.addView(tile,lp);
      Mini mini=new Mini(page);minis.add(mini);if(page.visible&&shownIndex(page)==h.pager.page)selected=mini;
      mini.setBackground(Glint.glass(h,16,0x36FFFFFF));mini.setAlpha(page.visible?1:.5f);
      mini.setContentDescription("Open page "+(i+1));mini.setOnClickListener(v->openPage(page));
      tile.addView(mini,new LinearLayout.LayoutParams(-1,-2));
      mini.setOnLongClickListener(v->{
        Haptics.pick(v);
        Rect bounds=new Rect();mini.getDrawingRect(bounds);offsetDescendantRectToMyCoords(mini,bounds);
        int gripX=Math.round(Glint.clamp(blankX-bounds.left,0,mini.getWidth())),gripY=Math.round(Glint.clamp(blankY-bounds.top,0,mini.getHeight()));
        return v.startDragAndDrop(ClipData.newPlainText("Reorder",""),new View.DragShadowBuilder(v){
          @Override public void onProvideShadowMetrics(Point size,Point touch){size.set(mini.getWidth(),mini.getHeight());touch.set(gripX,gripY);}
          @Override public void onDrawShadow(Canvas c){mini.drawPreview(c);}
        },page,0);
      });
      mini.setOnDragListener((v,event)->{
        Object from=event.getLocalState();if(!(from instanceof Page))return false;
        if(event.getAction()==DragEvent.ACTION_DROP&&from!=page){Haptics.tick(v);move((Page)from,page);}
        return true;
      });
      FrameLayout controls=new FrameLayout(h);
      CheckBox check=new PageCheck();check.setChecked(page.visible);
      check.setContentDescription((page.visible?"Hide":"Show")+" page "+(i+1));
      check.setEnabled(!page.visible||visibleCount()>1);check.setOnClickListener(v->toggle(page));controls.addView(check,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER));
      TextView options=Glint.text(h,"⋯",20,600,Glint.INK);options.setGravity(Gravity.CENTER);options.setContentDescription("Page "+(i+1)+" options");options.setOnClickListener(v->options(page));controls.addView(options,new FrameLayout.LayoutParams(dp(44),dp(48),Gravity.RIGHT));tile.addView(controls,new LinearLayout.LayoutParams(-1,dp(48)));
      if(i==pages.size()-1)for(int n=i%columns+1;n<columns;n++)row.addView(new View(h),new LinearLayout.LayoutParams(0,1,1));
    }
    apply(p);
  }

  final class PageCheck extends CheckBox {
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    PageCheck(){super(h);setButtonDrawable(null);setBackground(null);}
    @Override protected void onDraw(Canvas c){
      float x=getWidth()/2f,y=getHeight()/2f,r=dp(10);paint.setColor(isChecked()?0xFFF5F5F7:0x99FFFFFF);
      paint.setStyle(isChecked()?Paint.Style.FILL:Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));c.drawCircle(x,y,r,paint);
      if(isChecked()){
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setColor(0xFF242428);paint.setStrokeWidth(dp(2));
        c.drawLine(x-dp(4),y,x-dp(1),y+dp(3),paint);c.drawLine(x-dp(1),y+dp(3),x+dp(5),y-dp(4),paint);
      }
    }
  }

  void options(Page page){
    int i=pages.indexOf(page);Overlay.Sheet menu=new Overlay.Sheet(h,"Page "+(i+1));
    if(page.visible)h.settingRow(menu,"Open page","",()->{
      int index=0;for(Page p:pages){if(p==page)break;if(p.visible)index++;}
      menu.close();openPage(page);
    });
    if(i>0)h.settingRow(menu,"Move earlier","",()->{menu.close();move(page,pages.get(i-1));});
    if(i+1<pages.size())h.settingRow(menu,"Move later","",()->{menu.close();move(page,pages.get(i+1));});
    if(!page.visible||visibleCount()>1)h.settingRow(menu,"Delete page…","",()->{
      menu.close();Overlay.Sheet confirm=new Overlay.Sheet(h,"Delete page "+(i+1)+"?");
      confirm.content.addView(Glint.text(h,"Apps stay installed. Layout & recovery can undo this change.",15,450,Glint.INK2));
      h.settingRow(confirm,"Delete page","",()->{confirm.close();pages.remove(page);persist();});
      h.settingRow(confirm,"Cancel","",confirm::close);h.show(confirm);
    });
    h.show(menu);
  }

  final class Mini extends View {
    final ArrayList<Bitmap> icons=new ArrayList<>();final Paint paint=new Paint(3);final boolean stack;final Page page;
    Bitmap preview;boolean flightHidden;
    Mini(Page page){
      super(h);this.page=page;stack=page.stack;
      preview=page.preview;
      if(preview==null&&page.visible){
        int index=shownIndex(page);
        if(index<h.pager.pages.size()){
          View source=h.pager.pages.get(index);
          if(source.getWidth()>0&&source.getHeight()>0){
            float ratio=source.getHeight()/(float)source.getWidth();
            // Keep the flying page sharp at phone resolution; bound the other thumbnails to 16 MiB together.
            int width=Math.min(source.getWidth(),Math.min(1440,Math.max(1,(int)Math.sqrt(32*1024*1024/(4f*pages.size()*ratio)))));
            int height=Math.max(1,Math.round(ratio*width));
            preview=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);Canvas cv=new Canvas(preview);cv.scale(width/(float)source.getWidth(),height/(float)source.getHeight());source.draw(cv);
            page.preview=preview;
          }
        }
      }
      for(HomePins.Pin pin:page.apps){icons.add(pin.pkg.isEmpty()?null:h.icon(pin.pkg,dp(28)));if(icons.size()==32)break;}
    }
    @Override protected void onMeasure(int ws,int hs){
      int width=MeasureSpec.getSize(ws);
      float ratio=preview!=null?preview.getHeight()/(float)preview.getWidth():h.pager.getHeight()/(float)Math.max(1,h.pager.getWidth());
      setMeasuredDimension(width,Math.max(1,Math.round(width*ratio)));
    }
    @Override protected void onDraw(Canvas c){
      if(flightHidden)return;
      drawPreview(c);
    }
    void drawPreview(Canvas c){
      if(preview!=null){c.drawBitmap(preview,null,new RectF(0,0,getWidth(),getHeight()),paint);return;}
      float width=getWidth(),height=getHeight(),left=width*.12f,top=height*.1f,step=width*.19f;
      if(stack){paint.setColor(0x506F9BA0);c.drawRoundRect(left,top,width-left,top+height*.22f,dp(6),dp(6),paint);top+=height*.29f;}
      float pitch=Math.min(step,(height-top-dp(8))/Math.max(4,(icons.size()+3)/4));float side=Math.min(step*.75f,pitch*.82f);
      paint.setColor(-1);
      for(int i=0;i<icons.size();i++){Bitmap b=icons.get(i);if(b==null)continue;float x=left+i%4*step,y=top+i/4*pitch;c.drawBitmap(b,null,new RectF(x,y,x+side,y+side),paint);}
    }
  }

  static <T> void reorder(View handle,View target,T item,BiConsumer<T,T> drop){
    handle.setOnLongClickListener(v->{Haptics.pick(v);return v.startDragAndDrop(ClipData.newPlainText("Reorder",""),new View.DragShadowBuilder(target),item,0);});
    target.setOnDragListener((v,event)->{
      Object from=event.getLocalState();if(!item.getClass().isInstance(from))return false;
      switch(event.getAction()){
        case DragEvent.ACTION_DRAG_ENTERED:v.setScaleX(.96f);v.setScaleY(.96f);break;
        case DragEvent.ACTION_DRAG_EXITED:case DragEvent.ACTION_DRAG_ENDED:v.setScaleX(1);v.setScaleY(1);break;
        case DragEvent.ACTION_DROP:
          v.setScaleX(1);v.setScaleY(1);
          if(!item.equals(from)){Haptics.tick(v);@SuppressWarnings("unchecked") T source=(T)from;drop.accept(source,item);}break;
      }
      return true;
    });
  }
}
