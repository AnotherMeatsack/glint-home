package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** Photos' screens: Library (the grid), Collections, a pushed album, and the access explanation. */
final class PhotosPages {
  private PhotosPages(){}

  /** A navigation page: interactive back swipe (from the left edge, or anywhere when allowed) and a dim when covered. */
  abstract static class Page extends FrameLayout {
    final PhotosActivity a;final float d;final View dim;int insetTop,insetBottom;
    Page(PhotosActivity a){
      super(a);this.a=a;d=a.getResources().getDisplayMetrics().density;setBackgroundColor(PhotosUi.BG);setClickable(true);
      dim=new View(a);dim.setBackgroundColor(0xFF000000);dim.setAlpha(0);dim.setVisibility(GONE);
    }
    int dp(float v){return Math.round(v*d);}
    void insets(int top,int bottom){insetTop=top;insetBottom=bottom;}
    void onShown(){}
    void onRemoved(){}
    View blurSource(){return null;}
    void scrollToTop(){}
    boolean swipeAnywhere(){return true;}
    void covered(float t){if(t<=0.001f)dim.setVisibility(GONE);else{dim.setVisibility(VISIBLE);dim.setAlpha((PhotosUi.dark?0.4f:0.12f)*t);}}
    void addDim(){addView(dim,new LayoutParams(-1,-1));}

    float gx,gy;boolean edge,gesture;VelocityTracker vt;
    boolean canGoBack(){return a.tab==1&&a.stack.size()>1&&a.top()==this;}
    boolean allowFrom(float x){return x<dp(28)||swipeAnywhere();}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      if(!canGoBack())return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:gx=e.getX();gy=e.getY();gesture=false;edge=allowFrom(gx);if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);if(!edge||gesture)return gesture;float dx=e.getX()-gx,dy=e.getY()-gy;int slop=ViewConfiguration.get(a).getScaledTouchSlop();
          if(dx>slop&&dx>Math.abs(dy)*1.3f){gesture=true;gx=e.getX();a.backStart();getParent().requestDisallowInterceptTouchEvent(true);return true;}
          if(Math.abs(dy)>slop*2||dx<-slop)edge=false;return false;}
        case MotionEvent.ACTION_POINTER_DOWN:edge=false;return false;
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!gesture)return super.onTouchEvent(e);
      if(vt!=null)vt.addMovement(e);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:a.backDrag(Math.max(0,e.getX()-gx));return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}gesture=false;a.backRelease(e.getActionMasked()==MotionEvent.ACTION_CANCEL?-1:vx);return true;}
      }
      return true;
    }
  }

  // ==============================================================================================================
  /** Library: every photo and video, newest at the bottom, with the zoom levels and a date that follows the scroll. */
  static final class Library extends Page implements PhotosGrid.Host, PhotosStore.Listener {
    final PhotosGrid grid;final View scrim;PhotosUi.Glass topBlur;final TextView title,date;final PhotosUi.Segments segments;final TextView empty;final PhotosUi.Glass limited;
    Library(PhotosActivity a){
      super(a);
      grid=new PhotosGrid(a);grid.host=this;grid.minLevel=PhotosGrid.YEARS;grid.level=PhotosGrid.C5;grid.photoLevel=PhotosGrid.C5;
      grid.level=a.getSharedPreferences("photos",0).getInt("level",PhotosGrid.C5);if(grid.level<PhotosGrid.C9)grid.level=PhotosGrid.C5;grid.photoLevel=grid.level;
      addView(grid,new LayoutParams(-1,-1));
      scrim=new View(a);int b=PhotosUi.BG;
      scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{PhotosUi.alpha(b,0.9f),PhotosUi.alpha(b,0.7f),PhotosUi.alpha(b,0.4f),PhotosUi.alpha(b,0f)}));
      addView(scrim,new LayoutParams(-1,dp(150)));
      // Behind the title: the photos blurred, fading out downward, under the darkening gradient.
      topBlur=new PhotosUi.Glass(a,grid,0);topBlur.fade=true;topBlur.rim=false;topBlur.tint=PhotosUi.alpha(PhotosUi.BG,0.2f);
      addView(topBlur,indexOfChild(scrim),new LayoutParams(-1,dp(150)));
      LinearLayout head=new LinearLayout(a);head.setOrientation(LinearLayout.VERTICAL);head.setPadding(dp(20),0,dp(20),0);
      title=PhotosUi.line(a,"Library",34,720,PhotosUi.LABEL);head.addView(title);
      date=PhotosUi.line(a,"",15,600,PhotosUi.LABEL2);date.setPadding(0,dp(1),0,0);head.addView(date);
      title.setOnClickListener(v->grid.scrollToEnd(true));
      addView(head,new LayoutParams(-1,-2,Gravity.TOP));head.setTag("head");
      limited=new PhotosUi.Glass(a,grid,-1);TextView lt=PhotosUi.line(a,"Limited access · Manage",13,620,PhotosUi.BLUE);lt.setGravity(Gravity.CENTER);lt.setPadding(dp(14),0,dp(14),0);
      limited.addView(lt,new LayoutParams(-2,-1));limited.setContentDescription("Glint can see only the photos you selected. Manage access.");limited.setOnClickListener(v->a.manageAccess());PhotosUi.press(limited);
      limited.setVisibility(GONE);addView(limited,new LayoutParams(-2,dp(32),Gravity.TOP|Gravity.END));
      segments=new PhotosUi.Segments(a,grid,new String[]{"Years","Months","All Photos"});segments.listener=i->grid.showLevel(i==0?PhotosGrid.YEARS:i==1?PhotosGrid.MONTHS:grid.photoLevel);
      addView(segments,new LayoutParams(dp(270),dp(36),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
      empty=PhotosUi.text(a,"",17,600,PhotosUi.LABEL2);empty.setGravity(Gravity.CENTER);empty.setVisibility(GONE);addView(empty,new LayoutParams(-1,-2,Gravity.CENTER));
      grid.onDrawn=()->{segments.invalidate();topBlur.invalidate();if(limited.getVisibility()==VISIBLE)limited.invalidate();a.invalidateTabs();};
      addDim();
      a.store.listen(this);photosChanged();
    }
    @Override void insets(int top,int bottom){
      super.insets(top,bottom);
      View head=findViewWithTag("head");LayoutParams hl=(LayoutParams)head.getLayoutParams();hl.topMargin=top+dp(6);head.setLayoutParams(hl);
      LayoutParams sl=(LayoutParams)scrim.getLayoutParams();sl.height=top+dp(128);scrim.setLayoutParams(sl);
      LayoutParams bl=(LayoutParams)topBlur.getLayoutParams();bl.height=top+dp(112);topBlur.setLayoutParams(bl);
      LayoutParams ll=(LayoutParams)limited.getLayoutParams();ll.topMargin=top+dp(12);ll.rightMargin=dp(16);limited.setLayoutParams(ll);
      LayoutParams gl=(LayoutParams)segments.getLayoutParams();gl.bottomMargin=bottom+dp(84);segments.setLayoutParams(gl);
      grid.setInsets(top+dp(74),bottom+dp(134));
    }
    @Override View blurSource(){return grid;}
    @Override void scrollToTop(){grid.scrollToEnd(true);}
    @Override boolean swipeAnywhere(){return false;}
    @Override public void photosChanged(){
      grid.setItems(a.store.all);
      boolean none=a.store.loaded&&a.store.all.isEmpty();empty.setVisibility(none?VISIBLE:GONE);
      empty.setText(a.access==1?"No Photos Selected\n\nTap Manage to choose which photos Glint can see.":"No Photos or Videos\n\nPhotos and videos you take or save will appear here.");
      segments.setVisibility(none?GONE:VISIBLE);limited.setVisibility(a.access==1?VISIBLE:GONE);
      scrolled(grid);
    }
    @Override void onRemoved(){a.store.unlisten(this);}
    @Override public void open(PhotosGrid g,int index){a.openViewer(g,g.items,index);}
    @Override public void scrolled(PhotosGrid g){
      String l=g.label();if(g.items.isEmpty())l="";
      else if(PhotosGrid.photo(g.level)&&g.tTo<0&&g.scroll>=g.max()-dp(2))l=g.footer;
      if(!l.contentEquals(date.getText()))date.setText(l);
      segments.invalidate();a.invalidateTabs();
    }
    @Override public void levelChanged(PhotosGrid g){
      segments.select(g.level==PhotosGrid.YEARS?0:g.level==PhotosGrid.MONTHS?1:2,true);
      title.setText(g.level==PhotosGrid.YEARS?"Years":g.level==PhotosGrid.MONTHS?"Months":"Library");
      if(PhotosGrid.photo(g.level))a.getSharedPreferences("photos",0).edit().putInt("level",g.level).apply();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();levelChanged(grid);segments.select(grid.level==PhotosGrid.YEARS?0:grid.level==PhotosGrid.MONTHS?1:2,false);}
  }

  // ==============================================================================================================
  /** Collections: pinned smart albums and every album on the phone, in a scrolling page with a collapsing title. */
  static final class Collections extends Page implements PhotosStore.Listener {
    final BounceScroll scroll;final LinearLayout col;final PhotosUi.Glass bar;final TextView small;
    Collections(PhotosActivity a){
      super(a);
      scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);scroll.addView(col);
      addView(scroll,new LayoutParams(-1,-1));
      bar=new PhotosUi.Glass(a,scroll,0);bar.hairline=true;bar.material(0);small=PhotosUi.line(a,"Collections",17,660,PhotosUi.LABEL);small.setGravity(Gravity.CENTER);small.setAlpha(0);
      bar.addView(small,new LayoutParams(-1,dp(44),Gravity.BOTTOM));addView(bar,new LayoutParams(-1,dp(44)));
      small.setOnClickListener(v->scrollToTop());
      scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{bar.material(Math.min(1,y/(float)dp(10)));small.setAlpha(Math.max(0,Math.min(1,(y-dp(34))/(float)dp(14))));a.invalidateTabs();});
      addDim();
      a.store.listen(this);build();
    }
    @Override void insets(int top,int bottom){super.insets(top,bottom);LayoutParams bl=(LayoutParams)bar.getLayoutParams();bl.height=top+dp(44);bar.setLayoutParams(bl);col.setPadding(0,top+dp(6),0,bottom+dp(110));}
    @Override View blurSource(){return scroll;}
    @Override void scrollToTop(){scroll.smoothScrollTo(0,0);}
    @Override public void photosChanged(){build();}
    @Override void onRemoved(){a.store.unlisten(this);}
    void build(){
      col.removeAllViews();PhotosStore s=a.store;
      TextView big=PhotosUi.line(a,"Collections",34,720,PhotosUi.LABEL);big.setPadding(dp(20),dp(4),dp(20),dp(6));col.addView(big);
      section("Pinned");
      ArrayList<View> pins=new ArrayList<>();
      pins.add(tile("Favorites","heart.fill",s.list(PhotosStore.FAVORITES,0),PhotosStore.FAVORITES,0));
      pins.add(tile("Recently Added","clock",s.list(PhotosStore.RECENT,0),PhotosStore.RECENT,0));
      pins.add(tile("Videos","video",s.list(PhotosStore.VIDEOS,0),PhotosStore.VIDEOS,0));
      pins.add(tile("Screenshots","screenshot",s.list(PhotosStore.SCREENSHOTS,0),PhotosStore.SCREENSHOTS,0));
      grid2(pins);
      section("Albums");
      ArrayList<View> albums=new ArrayList<>();for(PhotosStore.Album al:s.albums)albums.add(tile(al.name,"photo",al.items,PhotosStore.ALBUM,al.id));
      if(albums.isEmpty()){TextView t=PhotosUi.text(a,s.loaded?"No albums yet.":"Loading…",15,500,PhotosUi.LABEL2);t.setPadding(dp(20),dp(6),dp(20),dp(6));col.addView(t);}
      else grid2(albums);
    }
    void section(String name){TextView t=PhotosUi.line(a,name,22,720,PhotosUi.LABEL);t.setPadding(dp(20),dp(22),dp(20),dp(10));col.addView(t);}
    void grid2(List<View> views){
      for(int i=0;i<views.size();i+=2){LinearLayout row=new LinearLayout(a);row.setPadding(dp(16),0,dp(16),dp(14));
        for(int k=0;k<2;k++){View v=i+k<views.size()?views.get(i+k):new View(a);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(k==0)lp.rightMargin=dp(6);else lp.leftMargin=dp(6);row.addView(v,lp);}
        col.addView(row);}
    }
    View tile(String name,String glyph,List<PhotosStore.Item> items,int kind,long bucket){
      LinearLayout t=new LinearLayout(a);t.setOrientation(LinearLayout.VERTICAL);
      Tile img=new Tile(a,items.isEmpty()?null:items.get(items.size()-1),glyph);t.addView(img,new LinearLayout.LayoutParams(-1,-2));
      TextView n=PhotosUi.line(a,name,15,600,PhotosUi.LABEL);n.setPadding(dp(2),dp(7),0,0);t.addView(n);
      TextView c=PhotosUi.line(a,String.format(java.util.Locale.getDefault(),"%,d",items.size()),13,500,PhotosUi.LABEL2);c.setPadding(dp(2),dp(1),0,0);t.addView(c);
      t.setContentDescription(name+", "+items.size()+" items");t.setOnClickListener(v->a.push(new Album(a,kind,bucket,name)));PhotosUi.press(t);return t;
    }
  }

  /** A collection's cover: its newest item, cropped square with continuous corners. */
  static final class Tile extends View implements PhotosThumbs.Wanter {
    final PhotosStore.Item item;final String glyph;final PhotosThumbs thumbs;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG),ph=new Paint(Paint.ANTI_ALIAS_FLAG),gp=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Rect src=new Rect();final RectF r=new RectF();final Matrix m=new Matrix();final Path gpath=new Path();Path shape;int sw;Bitmap last;BitmapShader shader;
    Tile(Context c,PhotosStore.Item item,String glyph){super(c);this.item=item;this.glyph=glyph;thumbs=PhotosThumbs.get(c);}
    @Override protected void onMeasure(int w,int h){int s=MeasureSpec.getSize(w);setMeasuredDimension(s,s);}
    @Override protected void onDraw(Canvas c){
      int s=getWidth();if(s==0)return;if(shape==null||sw!=s){sw=s;r.set(0,0,s,s);shape=Squircle.path(r,s*0.09f);}
      Bitmap b=null;int tier=PhotosThumbs.tierFor(s);
      if(item!=null){b=thumbs.get(item.id,tier);if(b==null){thumbs.request(item,tier,0,this,this);b=thumbs.best(item.id,tier);}}
      if(b!=null){if(b!=last){last=b;shader=new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);}PhotosGrid.cover(b,s,s,src);m.setRectToRect(new RectF(src),r,Matrix.ScaleToFit.FILL);shader.setLocalMatrix(m);p.setShader(shader);c.drawPath(shape,p);}
      else{ph.setColor(PhotosUi.dark?0xFF1C1C1E:0xFFF2F2F7);c.drawPath(shape,ph);gp.setColor(PhotosUi.LABEL3);float g=s*0.3f;PhotosUi.Icon.draw(c,glyph,gp,gpath,1.6f,(s-g)/2,(s-g)/2,g);}
      if(item!=null&&b!=null&&("heart.fill".equals(glyph)||"video".equals(glyph))){gp.setColor(0xFFFFFFFF);gp.setShadowLayer(4,0,1,0x66000000);float g=s*0.13f;PhotosUi.Icon.draw(c,glyph,gp,gpath,1.8f,s*0.06f,s-g-s*0.06f,g);gp.clearShadowLayer();}
    }
    @Override public boolean wants(int pos,int tier){return isAttachedToWindow();}
  }

  // ==============================================================================================================
  /** One collection pushed onto the stack: a grid under a glass bar, a large title that scrolls away into it. */
  static final class Album extends Page implements PhotosGrid.Host, PhotosStore.Listener {
    final int kind;final long bucket;final String name;final PhotosGrid grid;final PhotosUi.Glass bar,back;final TextView small,big,sub;final LinearLayout head;final TextView empty;
    Album(PhotosActivity a,int kind,long bucket,String name){
      super(a);this.kind=kind;this.bucket=bucket;this.name=name;
      grid=new PhotosGrid(a);grid.host=this;grid.minLevel=PhotosGrid.C9;grid.level=PhotosGrid.C3;grid.photoLevel=PhotosGrid.C3;grid.header=dp(70);
      addView(grid,new LayoutParams(-1,-1));
      head=new LinearLayout(a);head.setOrientation(LinearLayout.VERTICAL);head.setPadding(dp(20),0,dp(20),0);
      big=PhotosUi.line(a,name,30,720,PhotosUi.LABEL);head.addView(big);sub=PhotosUi.line(a,"",14,560,PhotosUi.LABEL2);head.addView(sub);
      addView(head,new LayoutParams(-1,-2,Gravity.TOP));
      bar=new PhotosUi.Glass(a,grid,0);bar.hairline=true;bar.material(0);
      small=PhotosUi.line(a,name,17,660,PhotosUi.LABEL);small.setGravity(Gravity.CENTER);small.setAlpha(0);LayoutParams sl=new LayoutParams(-1,dp(52),Gravity.BOTTOM);sl.leftMargin=sl.rightMargin=dp(70);bar.addView(small,sl);
      back=PhotosUi.circle(a,grid,"chevron.left","Back to Collections",a::pop);LayoutParams bl=new LayoutParams(dp(44),dp(44),Gravity.BOTTOM|Gravity.START);bl.leftMargin=dp(14);bl.bottomMargin=dp(4);bar.addView(back,bl);
      small.setOnClickListener(v->scrollToTop());
      addView(bar,new LayoutParams(-1,dp(52)));
      empty=PhotosUi.text(a,"",17,600,PhotosUi.LABEL2);empty.setGravity(Gravity.CENTER);empty.setVisibility(GONE);addView(empty,new LayoutParams(-1,-2,Gravity.CENTER));
      grid.onDrawn=()->{bar.invalidate();back.invalidate();a.invalidateTabs();};
      addDim();
      a.store.listen(this);photosChanged();
    }
    @Override void insets(int top,int bottom){
      super.insets(top,bottom);LayoutParams bl=(LayoutParams)bar.getLayoutParams();bl.height=top+dp(52);bar.setLayoutParams(bl);
      grid.setInsets(top+dp(52),bottom+dp(96));scrolled(grid);
    }
    @Override View blurSource(){return grid;}
    @Override void scrollToTop(){grid.stopMotion();grid.bounce.snapQuiet(grid.scroll);grid.bounce.tune(new float[]{0.55f,1f}).to(0);}
    @Override public void photosChanged(){
      List<PhotosStore.Item> l=a.store.list(kind,bucket);grid.setItems(l);sub.setText(PhotosStore.counts(l));
      empty.setVisibility(l.isEmpty()&&a.store.loaded?VISIBLE:GONE);
      empty.setText(kind==PhotosStore.FAVORITES?"No Favorites\n\nTap the heart on a photo or video to add it here.":kind==PhotosStore.RECENT?"Nothing Added Recently":"No Photos or Videos");
    }
    @Override void onRemoved(){a.store.unlisten(this);}
    @Override public void open(PhotosGrid g,int index){a.openViewer(g,g.items,index);}
    @Override public void scrolled(PhotosGrid g){
      head.setTranslationY(g.topInset+dp(10)-g.scroll);
      bar.material(Math.min(1,Math.max(0,g.scroll)/(float)dp(10)));small.setAlpha(Math.max(0,Math.min(1,(g.scroll-dp(40))/(float)dp(16))));
      back.invalidate();a.invalidateTabs();
    }
    @Override public void levelChanged(PhotosGrid g){}
  }

  // ==============================================================================================================
  /** Asked before anything is read: what the app does with photos, and the button that asks Android for access. */
  static final class Permission extends FrameLayout {
    final PhotosActivity a;final TextView button,note;
    Permission(PhotosActivity a){
      super(a);this.a=a;setBackgroundColor(PhotosUi.BG);
      BounceScroll scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);
      LinearLayout col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);int p=a.dp(32);col.setPadding(p,a.dp(80),p,a.dp(40));
      scroll.addView(col,new FrameLayout.LayoutParams(-1,-2));addView(scroll,new LayoutParams(-1,-1));
      View art=new View(a){final Paint pp=new Paint(Paint.ANTI_ALIAS_FLAG);final Path gp=new Path();
        @Override protected void onDraw(Canvas c){
          float w=getWidth();RectF r=new RectF(0,0,w,w);
          pp.setShader(new LinearGradient(0,0,w,w,new int[]{0xFFFFB86B,0xFFFF6F91,0xFF8F7BFF,0xFF4FC3F7},null,Shader.TileMode.CLAMP));c.drawPath(Squircle.path(r,w*0.23f),pp);pp.setShader(null);
          pp.setColor(0xFFFFFFFF);PhotosUi.Icon.draw(c,"photo",pp,gp,1.7f,w*0.2f,w*0.2f,w*0.6f);
        }};
      col.addView(art,new LinearLayout.LayoutParams(a.dp(96),a.dp(96)));
      TextView t=PhotosUi.text(a,"Your Photos, Here",30,720,PhotosUi.LABEL);t.setGravity(Gravity.CENTER);t.setPadding(0,a.dp(26),0,a.dp(12));col.addView(t);
      TextView b=PhotosUi.text(a,"Glint shows the photos and videos on this phone in a library you can scroll, zoom, favorite and share.\n\nEverything stays on your phone. Nothing is uploaded, and Glint doesn't read where your photos were taken.",16,470,PhotosUi.LABEL2);
      b.setGravity(Gravity.CENTER);b.setLineSpacing(0,1.2f);col.addView(b);
      View spacer=new View(a);col.addView(spacer,new LinearLayout.LayoutParams(1,0,1));
      button=PhotosUi.text(a,"Allow Access",17,640,0xFFFFFFFF);button.setGravity(Gravity.CENTER);
      button.setBackground(new GradientDrawable(){{setColor(PhotosUi.BLUE);setCornerRadius(a.dp(26));}});
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,a.dp(52));bp.topMargin=a.dp(36);col.addView(button,bp);
      button.setOnClickListener(v->a.askAccess());PhotosUi.press(button);
      note=PhotosUi.text(a,"You can allow all photos, or choose only some.",13,460,PhotosUi.LABEL3);note.setGravity(Gravity.CENTER);note.setPadding(0,a.dp(14),0,0);col.addView(note);
      refresh();
    }
    void refresh(){boolean settings=a.needsSettings();button.setText(settings?"Open Settings":"Allow Access");button.setContentDescription(button.getText());
      note.setText(settings?"Access was turned off. In Settings, open Permissions › Photos and videos.":"You can allow all photos, or choose only some.");}
  }
}
