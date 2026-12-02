# Showcase sources

Open **glint-showcase.blend** in Blender 5.2 or later. The handset is modeled geometry and its screen image is packed into the scene. Render the still with F12. The public video uses that artwork for the opening, followed by six screen recordings from an Android 13 emulator.

To reproduce the artwork and edit the film, use the files in `captures`. All capture media comes from the demonstration emulator. The app screenshots used in the gallery remain at full resolution there.

```sh
blender --background --factory-startup --python render_phone.py -- captures/public-home.png render
python3 compose.py captures render/handset.png ../media ../source/res/font/inter.ttf
```

The compositor uses Pillow with variable-font support, FFmpeg with libx264, and FFprobe. The final H.264 video is silent with instructions embedded in the picture.

The separate [Library search demonstration](../media/library-page-search.mp4) shows build 21. The original video and full-size screenshots are in `captures/`.
