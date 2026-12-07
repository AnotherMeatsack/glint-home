# Glint 1.4.1 — Clear glass

Glint now keeps wallpaper sharp through the center of its glass, with refraction and subtle color separation at the edges. Weather cards add a translucent tint for the current conditions, and the glass stays aligned as you move between Home and the widget wall.

- A liquid drop follows touch across Home, widgets and the App Library, including S Pen hover. Turn it off in Glint settings; Reduce Motion also disables the drop.
- Glass follows the scale of moving cards, with gentler highlights, improved text contrast and rounded widget-stack clipping.
- Choose a wallpaper photo through Glint to let the glass bend the same photo behind it. The copy stays on the phone. If an existing wallpaper cannot be read, glass uses a translucent fallback.
- Keeps the continuous app-opening fix, dock editing, icon packs, widget resizing and signed updates from 1.3.1.

## Upgrade

Install **Glint-1.4.1.apk** over the official public edition. The package remains `dev.glint.launcher`, with the existing public signing key and version code 39 (1.3.1 used 38). Android may ask you to choose Glint as Home again.

The personal edition retains its separate package, signing identity, stored settings and private update configuration. This public APK does not update the personal edition.

## Requirements and limits

Android 12 or later. The refracting glass and touch drop use Android 13+ shaders; Android 12 uses a translucent fallback. Wallpaper refraction requires a readable static wallpaper or a photo chosen through Glint. Other live wallpapers cannot be sampled.

Screenshots and the older gesture demo predate this glass update. See [verification](VERIFICATION.md) for checks and remaining device-review limits.
