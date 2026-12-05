"""Build the cover and portrait demo from Blender artwork and emulator recordings.

Usage: python3 compose.py CAPTURE_DIR BLENDER_HANDSET_PNG MEDIA_DIR INTER_TTF
Requires Pillow, ffmpeg, and ffprobe.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import math, subprocess, sys, tempfile

frames, handset, media, font = map(Path, sys.argv[1:])
media.mkdir(parents=True, exist_ok=True)
white, muted, mint = '#faf6ed', '#bdc8c9', '#b4efd9'
def face(size, weight=460):
    f=ImageFont.truetype(str(font),size)
    try:
        axes=f.get_variation_axes()
        f.set_variation_by_axes([weight if a['name']==b'Weight' else a['default'] for a in axes])
    except (ValueError,OSError):
        pass
    return f

def field(size):
    small=Image.new('RGB',(180,200))
    pts=[]
    for j in range(200):
        y=j/200
        for i in range(180):
            x=i/180
            a=math.exp(-((x-.70)**2/.15+(y-.38)**2/.33))
            b=math.exp(-((x-.09)**2/.21+(y-.98)**2/.18))
            pts.append((int(9+21*a+22*b),int(16+34*a+11*b),int(24+32*a+12*b)))
    small.putdata(pts)
    return small.resize(size, Image.Resampling.BICUBIC)
def label(draw,xy,text,size,color=white,weight=460):
    draw.text(xy,text,font=face(size,weight),fill=color,stroke_width=0)
def device(canvas, size, pos):
    mock=Image.open(handset).convert('RGBA')
    mock.thumbnail(size,Image.Resampling.LANCZOS)
    canvas.paste(mock,pos,mock)
def hero():
    canvas=field((1500,820)); draw=ImageDraw.Draw(canvas)
    label(draw,(94,101),'GLINT  /  ANDROID HOME',24,mint,600)
    label(draw,(86,208),'Home feels',95,white,520)
    label(draw,(86,316),'familiar.',113,white,540)
    label(draw,(94,514),'The home-screen gestures you remember',32,muted)
    label(draw,(94,560),'from iPhone, on your Android phone.',32,muted)
    device(canvas,(560,795),(850,13))
    canvas.save(media/'cover.jpg',quality=92,subsampling=0)
hero()

for name,source in [('home','public-home'),('search','search-demo'),('library','library')]:
    Image.open(frames/(source+'.png')).convert('RGB').save(media/(name+'.jpg'),quality=92,subsampling=0)
def run(*args):
    subprocess.run(['ffmpeg','-loglevel','error','-y',*map(str,args)],check=True)
def encode(*args):
    run(*args,'-c:v','libx264','-preset','fast','-crf','19','-pix_fmt','yuv420p','-an',out)
with tempfile.TemporaryDirectory() as tmp:
    work=Path(tmp); segments=[]
    base=field((810,1620))
    cover=base.copy();draw=ImageDraw.Draw(cover)
    label(draw,(60,45),'GLINT   /   ANDROID HOME',21,mint,610)
    label(draw,(52,132),'An Android home',76,white,530)
    label(draw,(52,224),'for iPhone habits.',76,white,530)
    device(cover,(750,1090),(64,365))
    label(draw,(60,1480),'Recorded on Android 13',28,muted)
    still=work/'intro.png';cover.save(still)
    output_opts=['-r','30','-threads','4']
    out=work/'00.mp4';encode('-loop',1,'-framerate',30,'-i',still,'-t',2.4,*output_opts);segments.append(out)
    cuts=[
        ('search','Pull down to search.','Type the name of an installed app.'),
        ('pin-notes','Carry it straight Home.','Hold the search result, slide it out, then release.'),
        ('group','Move apps together.','Keep holding. Tap more apps and pause at the edge.'),
        ('widgets','Change the widget.','Drag the side handle. Scroll inside a list to read.'),
        ('library','Swipe into the Library.','Slide to your folders. Tap an app or open a category.'),
        ('back','Swipe back Home.','Your app pages are right where you left them.'),
    ]
    for i,(clip,title,body) in enumerate(cuts,1):
        panel=base.copy();draw=ImageDraw.Draw(panel)
        label(draw,(39,18),'GLINT   /   ANDROID HOME',18,mint,610)
        label(draw,(35,53),title,51,white,570)
        label(draw,(39,122),body,24,muted)
        draw.rounded_rectangle((73,182,737,1606),radius=28,fill='#0b1015',outline='#627178',width=2)
        still=work/'plate.png';panel.save(still);out=work/f'{i:02}.mp4'
        encode('-loop',1,'-framerate',30,'-i',still,'-i',frames/(clip+'.mp4'),'-filter_complex','[1:v]fps=30,scale=650:1408,setsar=1[v];[0:v][v]overlay=80:190:shortest=1',*output_opts)
        segments.append(out)
    listing=work/'cuts.txt';listing.write_text(''.join("file '"+p.name+"'\n" for p in segments))
    run('-f','concat','-safe',0,'-i',listing,'-c','copy','-movflags','+faststart',media/'glint-demo.mp4')
