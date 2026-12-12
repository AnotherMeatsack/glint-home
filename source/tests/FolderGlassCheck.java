package dev.glint.launcher;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import java.util.concurrent.atomic.AtomicReference;
/**
 * Folders on Home and in the dock are the same live glass as the widgets and the dock: a glass surface behind the
 * apps, clipped to the icon shape, no baked shadow showing through, the whole plate shading when pressed, and the
 * long-press lift staying glass. Disposable emulators only; it overwrites the layout and the wallpaper.
 */
public final class FolderGlassCheck extends Instrumentation {
 int checks; volatile HomeActivity home;
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void callActivityOnResume(Activity a){super.callActivityOnResume(a);if(a instanceof HomeActivity)home=(HomeActivity)a;}
 void require(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 void main(Runnable r){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{r.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new RuntimeException(error.get());}
 void capture(String name)throws Exception{Bitmap image=getUiAutomation().takeScreenshot();require(image!=null,"Screenshot unavailable");try(java.io.FileOutputStream stream=new java.io.FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir(null),name))){image.compress(Bitmap.CompressFormat.PNG,100,stream);}image.recycle();}
 void glassFolder(IconView icon,String where){
  require(icon.glass,where+": folder is not glass");
  require(icon.getBackground() instanceof LiquidGlass.Surface,where+": no live glass behind the folder");
  require(icon.getClipToOutline(),where+": glass not clipped to the icon shape");
  require(!icon.shadow,where+": baked shadow would show through the glass");
  LiquidGlass.Surface s=(LiquidGlass.Surface)icon.getBackground();
  require(s.style==LiquidGlass.Style.REGULAR&&s.tint==Glint.CARD_TINT,where+": not the widgets' material");
  require(LiquidGlass.overPhoto(s.tint,false)==LiquidGlass.overPhoto(0x3D101014,false),where+": tint over a photo differs from the dock's");
  Bitmap b=((android.graphics.drawable.BitmapDrawable)icon.getDrawable()).getBitmap();
  require(Color.alpha(b.getPixel(b.getWidth()/2,Math.round(b.getHeight()*0.06f)))==0,where+": the grey plate is still baked into the artwork");
 }
 public void onStart(){Bundle result=new Bundle();try{
  require("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE),"Disposable emulator required");
  Context c=getTargetContext();
  c.getSharedPreferences("studio",0).edit().putBoolean("welcomed",true).putBoolean("system_wallpaper",false)
   .putString(HomePins.KEY,"[{\"name\":\"Settings\",\"package\":\"com.android.settings\"},{\"name\":\"Utilities\",\"package\":\"@folder:f1\"},{\"name\":\"Clock\",\"package\":\"@clock\"},{\"name\":\"Create\",\"package\":\"@folder:f2\"}]")
   .putString("folders_v1","{\"f1\":{\"name\":\"Utilities\",\"apps\":[{\"name\":\"Calculator\",\"package\":\"@calculator\"},{\"name\":\"Notes\",\"package\":\"@notes\"},{\"name\":\"Settings\",\"package\":\"com.android.settings\"},{\"name\":\"Clock\",\"package\":\"@clock\"}]},\"f2\":{\"name\":\"Create\",\"apps\":[{\"name\":\"Notes\",\"package\":\"@notes\"},{\"name\":\"Calculator\",\"package\":\"@calculator\"}]}}")
   .putString("dock_apps_v1","[\"@notes\",\"@folder:f2\",\"com.android.settings\",\"@clock\"]")
   .commit();
  c.getSharedPreferences("appearance",0).edit().putBoolean("reduce_motion",false).putBoolean("icon_labels",true).commit();
  c.startActivity(new Intent(c,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  for(int i=0;i<80&&(home==null||!home.hasWindowFocus());i++)Thread.sleep(100);
  require(home!=null&&home.hasWindowFocus(),"Home did not launch");Thread.sleep(1000);
  // A bright, green, photo-like wallpaper: the case where a grey folder looked unlike the clear widgets.
  Bitmap art=Bitmap.createBitmap(540,1170,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(art);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  paint.setShader(new LinearGradient(0,0,0,1170,new int[]{0xFF9CC8E8,0xFFE8F0D8,0xFF5E9A3A,0xFF2F5D22},new float[]{0,.35f,.62f,1},Shader.TileMode.CLAMP));canvas.drawRect(0,0,540,1170,paint);paint.setShader(null);
  paint.setColor(0xFFF6E7A6);canvas.drawCircle(400,240,110,paint);paint.setColor(0xFF3F7F2E);canvas.drawCircle(90,760,230,paint);paint.setColor(0xFF7DB84F);canvas.drawCircle(470,860,200,paint);
  java.io.File photo=new java.io.File(c.getCacheDir(),"folder-glass-wallpaper.png");try(java.io.FileOutputStream stream=new java.io.FileOutputStream(photo)){art.compress(Bitmap.CompressFormat.PNG,100,stream);}art.recycle();
  AtomicReference<Boolean> chosen=new AtomicReference<>();main(()->GlassWallpaper.choose(home,android.net.Uri.fromFile(photo),ok->{if(ok)home.syncBackdrop();chosen.set(ok);}));
  for(int i=0;i<120&&chosen.get()==null;i++)Thread.sleep(100);
  require(Boolean.TRUE.equals(chosen.get()),"Wallpaper selection failed");photo.delete();
  main(()->{home.refreshIcons();home.goHome(false);});Thread.sleep(1500);
  AtomicReference<AppGrid.Tile> folder=new AtomicReference<>();AtomicReference<IconView> app=new AtomicReference<>();
  main(()->{
   require(GlassWallpaper.ready()&&LiquidGlass.available(),"Photo glass unavailable");
   int folders=0;
   for(AppGrid g:home.grids)for(AppGrid.Tile t:g.tiles){
    if(Folders.is(t.item.pkg)){glassFolder(t.icon,"Home "+t.item.name);folders++;if(folder.get()==null)folder.set(t);}
    else if("@tools".equals(t.item.pkg))glassFolder(t.icon,"Tools folder");
    else if(!t.item.empty()){require(!t.icon.glass&&!(t.icon.getBackground() instanceof LiquidGlass.Surface),"An app icon became glass");if(app.get()==null)app.set(t.icon);}
   }
   require(folders==2,"Expected two folders on Home, saw "+folders);
   int docked=0;
   for(int i=0;i<home.dock.getChildCount();i++){View cell=home.dock.getChildAt(i);if(Folders.is(String.valueOf(cell.getTag()))){glassFolder((IconView)((ViewGroup)cell).getChildAt(0),"Dock folder");docked++;}}
   require(docked==1,"Expected the folder in the dock");
  });
  capture("folder-glass-home.png");
  // Pressing shades the whole plate, not just the apps on it; an app still shades its artwork.
  main(()->{IconView i=folder.get().icon;AppGrid.press(i,true);require(i.shade==0x5C&&i.getColorFilter()==null,"Pressed folder did not shade its plate");
   AppGrid.press(app.get(),true);require(app.get().getColorFilter()!=null,"Pressed app lost its shade");});
  Thread.sleep(150);capture("folder-glass-pressed.png");
  main(()->{AppGrid.press(folder.get().icon,false);AppGrid.press(app.get(),false);});Thread.sleep(400);
  main(()->{require(folder.get().icon.shade==0,"Folder stayed shaded after release");require(app.get().getColorFilter()==null,"App stayed shaded after release");});
  // Long press: the folder lifts as glass, with no shadow under it.
  main(()->{AppGrid.Tile t=folder.get();AppGrid g=null;for(AppGrid x:home.grids)if(x.tiles.contains(t))g=x;home.showMenu(t.item,g.tiles.indexOf(t),t.icon);});
  Thread.sleep(700);
  main(()->{Overlay.IconMenu m=null;for(Overlay o:home.open)if(o instanceof Overlay.IconMenu)m=(Overlay.IconMenu)o;require(m!=null,"Menu did not open");
   require(m.lifted.getBackground() instanceof LiquidGlass.Surface&&m.lifted.getClipToOutline(),"Lifted folder is not glass");require(m.lifted.getElevation()==0,"Lifted glass casts a shadow through itself");});
  capture("folder-glass-menu.png");
  main(()->home.closeAll(false));Thread.sleep(500);
  main(()->require(folder.get().icon.getVisibility()==View.VISIBLE,"Folder did not come back after the menu"));
  result.putString("result","passed");result.putInt("checks",checks);
 }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
 finish(result.containsKey("error")?0:-1,result);}
}
