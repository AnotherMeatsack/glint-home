package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.SparseArray;
import android.widget.ImageView;

/**
 * An app icon with a baked soft shadow. A live elevation shadow per icon is re-rendered by the GPU every frame
 * (and re-tessellated while icons wiggle); one shared shadow image drawn under each icon costs almost nothing
 * and moves, scales and fades with the icon because it's part of the icon's own drawing.
 */
final class IconView extends ImageView {
  private static final SparseArray<Bitmap> SHADOWS=new SparseArray<>();
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  boolean shadow=true;
  /** A folder of live glass (see {@link Squircle#glassFolder}): pressing shades the whole plate, not just the apps on it. */
  boolean glass;int shade;
  private final Paint shadePaint=new Paint(Paint.ANTI_ALIAS_FLAG);private Path shadePath;private int shadeSize;
  void shade(int alpha){alpha=Math.max(0,Math.min(255,alpha));if(alpha!=shade){shade=alpha;invalidate();}}

  IconView(Context c){super(c);}

  @Override public void setImageDrawable(Drawable drawable){
    if(drawable instanceof BitmapDrawable){
      // Filtering smooths the artwork; edge AA smooths the bitmap's outer rectangle as the tile wiggles.
      BitmapDrawable bitmap=(BitmapDrawable)drawable;
      bitmap.setAntiAlias(true);bitmap.setFilterBitmap(true);
    }
    super.setImageDrawable(drawable);
  }

  static synchronized Bitmap shadow(Context c,int size){
    Bitmap b=SHADOWS.get(size);if(b!=null)return b;
    float d=c.getResources().getDisplayMetrics().density;int pad=Math.round(8*d);
    b=Bitmap.createBitmap(size+2*pad,size+2*pad,Bitmap.Config.ARGB_8888);
    Canvas cv=new Canvas(b);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Path path=Squircle.icon(size);
    // Ambient: a faint halo all round. Key: a soft shadow just below, as if lit from above.
    p.setColor(0x1A000000);p.setMaskFilter(new BlurMaskFilter(2.2f*d,BlurMaskFilter.Blur.NORMAL));
    cv.save();cv.translate(pad,pad);cv.drawPath(path,p);cv.restore();
    p.setColor(0x38000000);p.setMaskFilter(new BlurMaskFilter(3.4f*d,BlurMaskFilter.Blur.NORMAL));
    cv.save();cv.translate(pad,pad+1.6f*d);cv.scale(0.96f,0.96f,size/2f,size/2f);cv.drawPath(path,p);cv.restore();
    SHADOWS.put(size,b);
    return b;
  }

  @Override protected void onDraw(Canvas c){
    int w=getWidth();
    if(shadow&&w>0&&getDrawable()!=null){Bitmap s=shadow(getContext(),w);float pad=(s.getWidth()-w)/2f;c.drawBitmap(s,-pad,-pad,paint);}
    super.onDraw(c);
    if(glass&&shade>0&&w>0){
      if(shadePath==null||shadeSize!=w){shadePath=Squircle.icon(w);shadeSize=w;}
      shadePaint.setColor(shade<<24);c.drawPath(shadePath,shadePaint);
    }
  }
}
