package dev.glint.launcher;

import android.content.Context;
import android.media.ExifInterface;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.*;

/** The Info sheet: when, the file, the camera and its settings (from EXIF), size and album. Read off the main thread. */
final class PhotosInfo {
  private PhotosInfo(){}

  static final class Exif{String camera="",lens="",iso="",focal="",ev="",aperture="",shutter="";int w,h;}

  static PhotosUi.Sheet show(PhotosActivity a,PhotosStore.Item it,PhotosViewer viewer){
    PhotosUi.Sheet s=new PhotosUi.Sheet(a,null);LinearLayout body=s.body;
    Date when=new Date(it.taken);
    String head=new SimpleDateFormat("EEEE",Locale.getDefault()).format(when)+"  ·  "+java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(when)+"  ·  "+android.text.format.DateFormat.getTimeFormat(a).format(when);
    TextView h=PhotosUi.text(a,head,15,640,PhotosUi.LABEL);h.setPadding(a.dp(20),a.dp(14),a.dp(20),a.dp(2));body.addView(h);

    LinearLayout card=PhotosUi.card(a);body.addView(card);
    LinearLayout top=new LinearLayout(a);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(a.dp(16),a.dp(14),a.dp(16),a.dp(4));
    TextView name=PhotosUi.line(a,it.name.isEmpty()?"Untitled":it.name,16,640,PhotosUi.LABEL);top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
    TextView fmt=PhotosUi.text(a,format(it),11,700,PhotosUi.LABEL2);fmt.setPadding(a.dp(7),a.dp(3),a.dp(7),a.dp(3));
    fmt.setBackground(new android.graphics.drawable.GradientDrawable(){{setColor(PhotosUi.dark?0x33FFFFFF:0x14000000);setCornerRadius(a.dp(5));}});top.addView(fmt);card.addView(top);
    TextView camera=PhotosUi.line(a,it.video?"Video":"…",15,520,PhotosUi.LABEL);camera.setPadding(a.dp(16),a.dp(2),a.dp(16),0);card.addView(camera);
    TextView lens=PhotosUi.line(a,it.video?"Length "+(it.dur.isEmpty()?"0:00":it.dur):"",13,480,PhotosUi.LABEL2);lens.setPadding(a.dp(16),a.dp(2),a.dp(16),a.dp(12));card.addView(lens);
    card.addView(PhotosUi.hairline(a,16));
    TextView meta=PhotosUi.line(a,meta(a,it,0,0),13,520,PhotosUi.LABEL2);meta.setPadding(a.dp(16),a.dp(11),a.dp(16),a.dp(11));card.addView(meta);
    View specLine=PhotosUi.hairline(a,0);LinearLayout specs=new LinearLayout(a);specs.setPadding(0,a.dp(10),0,a.dp(12));
    specLine.setVisibility(View.GONE);specs.setVisibility(View.GONE);card.addView(specLine);card.addView(specs);

    LinearLayout album=PhotosUi.card(a);body.addView(album);
    album.addView(row(a,"folder",it.bucket.isEmpty()?"Not in an album":it.bucket,it.path.isEmpty()?"":it.path.replaceAll("/$","")));
    album.addView(PhotosUi.hairline(a,52));
    album.addView(row(a,"download","Added to the library",java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT).format(new Date(it.added))));
    TextView note=PhotosUi.text(a,"Location isn't shown: Glint reads photos without the location permission.",12,460,PhotosUi.LABEL3);note.setPadding(a.dp(24),a.dp(10),a.dp(24),0);
    if(!it.video)body.addView(note);

    if(viewer!=null)s.progress=viewer::infoProgress;
    s.insets(a.insetBottom);s.open(a.overlay);a.sheet=s;s.onClosed=()->{if(a.sheet==s)a.sheet=null;};

    if(!it.video){
      new Thread(()->{
        Exif e=read(a,it);
        a.runOnUiThread(()->{
          camera.setText(e.camera.isEmpty()?"No camera details":e.camera);camera.setTextColor(e.camera.isEmpty()?PhotosUi.LABEL2:PhotosUi.LABEL);
          lens.setText(e.lens);lens.setVisibility(e.lens.isEmpty()?View.GONE:View.VISIBLE);if(e.lens.isEmpty())camera.setPadding(a.dp(16),a.dp(2),a.dp(16),a.dp(12));
          meta.setText(meta(a,it,e.w,e.h));
          String[] vals={e.iso,e.focal,e.ev,e.aperture,e.shutter};boolean any=false;for(String v:vals)if(!v.isEmpty())any=true;
          if(any){specs.removeAllViews();for(int i=0;i<vals.length;i++){if(i>0){View sep=new View(a);sep.setBackgroundColor(PhotosUi.SEP);specs.addView(sep,new LinearLayout.LayoutParams(Math.max(1,a.dp(0.5f)),-1));}
              TextView t=PhotosUi.line(a,vals[i].isEmpty()?"–":vals[i],13,540,PhotosUi.LABEL2);t.setGravity(Gravity.CENTER);specs.addView(t,new LinearLayout.LayoutParams(0,-2,1));}
            specLine.setVisibility(View.VISIBLE);specs.setVisibility(View.VISIBLE);}
        });
      },"photos-exif").start();
    }
    return s;
  }

  static View row(Context c,String glyph,String title,String sub){
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(PhotosUi.dp(c,16),PhotosUi.dp(c,10),PhotosUi.dp(c,16),PhotosUi.dp(c,10));r.setMinimumHeight(PhotosUi.dp(c,52));
    ImageView g=new ImageView(c);PhotosUi.Icon ic=new PhotosUi.Icon(glyph,PhotosUi.BLUE);g.setImageDrawable(ic);r.addView(g,new LinearLayout.LayoutParams(PhotosUi.dp(c,22),PhotosUi.dp(c,22)));
    LinearLayout col=new LinearLayout(c);col.setOrientation(LinearLayout.VERTICAL);col.setPadding(PhotosUi.dp(c,14),0,0,0);
    col.addView(PhotosUi.line(c,title,15,520,PhotosUi.LABEL));if(!sub.isEmpty())col.addView(PhotosUi.line(c,sub,13,460,PhotosUi.LABEL2));
    r.addView(col,new LinearLayout.LayoutParams(0,-2,1));return r;
  }

  static String format(PhotosStore.Item it){
    String m=it.mime.toLowerCase(Locale.ROOT);int k=m.indexOf('/');String sub=k>=0?m.substring(k+1):m;
    if(sub.contains("jpeg")||sub.contains("jpg"))return "JPEG";if(sub.contains("heic")||sub.contains("heif"))return "HEIF";if(sub.contains("quicktime"))return "MOV";
    if(sub.isEmpty())return it.video?"VIDEO":"PHOTO";return sub.replace("x-","").toUpperCase(Locale.ROOT);
  }
  static String meta(Context c,PhotosStore.Item it,int ew,int eh){
    boolean rot=it.orientation==90||it.orientation==270;int w=ew>0?ew:rot?it.h:it.w,h=eh>0?eh:rot?it.w:it.h;
    ArrayList<String> parts=new ArrayList<>();
    if(w>0&&h>0){if(!it.video){double mp=w*(double)h/1e6;parts.add(mp>=10?Math.round(mp)+" MP":String.format(Locale.getDefault(),"%.1f MP",mp));}parts.add(w+" × "+h);}
    if(it.size>0)parts.add(Formatter.formatShortFileSize(c,it.size));
    return parts.isEmpty()?"Unknown size":String.join("  ·  ",parts);
  }

  static Exif read(Context c,PhotosStore.Item it){
    Exif e=new Exif();
    try(InputStream in=c.getContentResolver().openInputStream(it.uri)){
      if(in==null)return e;ExifInterface x=new ExifInterface(in);
      String make=nz(x.getAttribute(ExifInterface.TAG_MAKE)).trim(),model=nz(x.getAttribute(ExifInterface.TAG_MODEL)).trim();e.camera=camera(make,model);
      double f=x.getAttributeDouble(ExifInterface.TAG_F_NUMBER,0);if(f>0)e.aperture="ƒ"+trim(f);
      double t=x.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME,0);if(t>0)e.shutter=t<1?"1/"+Math.round(1/t)+" s":trim(t)+" s";
      int iso=x.getAttributeInt("PhotographicSensitivity",x.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS,0));if(iso>0)e.iso="ISO "+iso;
      double fl=x.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH,0);int f35=x.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,0);
      if(f35>0)e.focal=f35+" mm";else if(fl>0)e.focal=trim(fl)+" mm";
      if(x.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)!=null){double ev=x.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE,0);e.ev=(ev==0?"0":(ev>0?"+":"")+trim(ev))+" ev";}
      String lensModel=nz(x.getAttribute("LensModel")).trim();
      String kind=f35<=0?"":f35<=17?"Ultra Wide Camera":f35<=35?"Wide Camera":"Telephoto Camera";
      StringBuilder l=new StringBuilder(kind.isEmpty()?lensModel:kind);if(!e.focal.isEmpty()){if(l.length()>0)l.append(" — ");l.append(e.focal);}if(!e.aperture.isEmpty()){if(l.length()>0)l.append(" ");l.append(e.aperture);}
      e.lens=l.toString();
      int w=x.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH,0),h=x.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH,0);int o=x.getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
      boolean rot=o==ExifInterface.ORIENTATION_ROTATE_90||o==ExifInterface.ORIENTATION_ROTATE_270||o==ExifInterface.ORIENTATION_TRANSPOSE||o==ExifInterface.ORIENTATION_TRANSVERSE;
      if(w>0&&h>0){e.w=rot?h:w;e.h=rot?w:h;}
    }catch(Exception ignored){}
    return e;
  }
  static String nz(String s){return s==null?"":s;}
  static String trim(double v){if(Math.abs(v-Math.round(v))<0.05)return String.valueOf(Math.round(v));return String.format(Locale.getDefault(),"%.1f",v);}
  /** Friendly names for common phones; otherwise the make and model as written. */
  static String camera(String make,String model){
    if(make.isEmpty()&&model.isEmpty())return "";
    String m=model.toUpperCase(Locale.ROOT);
    String[][] samsung={{"SM-S938","Galaxy S25 Ultra"},{"SM-S936","Galaxy S25+"},{"SM-S931","Galaxy S25"},{"SM-S937","Galaxy S25 Edge"},{"SM-S928","Galaxy S24 Ultra"},{"SM-S926","Galaxy S24+"},{"SM-S921","Galaxy S24"},
      {"SM-S918","Galaxy S23 Ultra"},{"SM-S916","Galaxy S23+"},{"SM-S911","Galaxy S23"},{"SM-S908","Galaxy S22 Ultra"},{"SM-F966","Galaxy Z Fold7"},{"SM-F956","Galaxy Z Fold6"},{"SM-F766","Galaxy Z Flip7"},{"SM-F741","Galaxy Z Flip6"}};
    for(String[] s:samsung)if(m.startsWith(s[0]))return "Samsung "+s[1];
    String mk=make.isEmpty()?"":Character.toUpperCase(make.charAt(0))+make.substring(1).toLowerCase(Locale.ROOT);
    if(make.equalsIgnoreCase("apple"))mk="Apple";
    if(model.toLowerCase(Locale.ROOT).startsWith(make.toLowerCase(Locale.ROOT))||mk.isEmpty())return model;
    return (mk+" "+model).trim();
  }
}
