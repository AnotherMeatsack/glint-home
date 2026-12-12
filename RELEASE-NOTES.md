# Glint 1.5.5 — Music and glass

## Now Playing

- Tap the waveform on Home or the widget page to try **Flow** or **Spectrum**. Both take their colors from the album cover. Play lifts the light with a small bounce. Pause lets it sink to a thin line. Tap again mid-fade and it picks up where you left it.
- Motion follows playback by default. Optional **Live audio for Apple Music** uses Android’s mixed output and requires microphone permission. Other apps can be audible in that mix. Levels stay on the phone. A green dot shows when live levels are available.

## Details you can feel

- A folder keeps its glass as you lift it, and pressing anywhere on the tile shades the whole surface. The reflection follows your finger and settles smoothly through quick taps.
- Clock and Photos land on the tab where you lift your finger. Toolbar buttons in Clock, Calendar, Notes, Mail and Glint Browser ease back after a tap or a canceled gesture.
- The assistant has brighter text. The weather widget respects your temperature units and keeps the current hour, daily range and spoken forecast in sync.

## Install or upgrade

Open [Glint-1.5.5.apk](downloads/Glint-1.5.5.apk) on Android 12 or later. Existing users can also open **Settings → Glint updates** and install over their current copy to keep their layout. On a new phone, open Glint to try search before choosing your default Home. Notification access enables player controls. Live audio stays off until you enable it.

# Glint 1.5.2 — Clear glass and iPhone motion

## Glass that looks like glass

- Over a photo wallpaper, the widgets, dock, Search, folders, the App Library and Control Center are clear glass again: colourful, bending the picture behind them, and all matching. Only the brightest parts of the photo are softened.
- Light words carry a soft shadow, as on iPhone's clear widgets, so they stay readable on a bright picture.
- The edit bar's buttons (Widget, Settings, Wallpaper, Undo and Redo) use the same glass. 1.5.1's darker smoke is gone.

## Opening and closing, as on iPhone

- **Coming back from an app,** Home lands the way iPhone's does. It starts a little small, blurred and dimmed behind the app, then settles at full size and sharp in about a quarter of a second, with no bounce. With gesture navigation this starts as you swipe, while the app flies into its icon.
- **Opening an app,** Home blurs and darkens behind it instead of zooming, and the app grows from a small card over its own icon.
- Reduce Motion and the Instant opening style still skip all of it.

Upgrading keeps your arrangement and settings.

# Glint 1.5 — Adaptive

Everything below arrived in 1.5 and is included in 1.5.2.

Glint now fits the screen it runs on: phones, tablets, foldables and split screen. Your arrangement stays exactly as you made it.

## One Home, every shape

- **Phones look and behave as before.** The 1.4.4 → 1.5 upgrade leaves your saved layout untouched.
- **Wide screens (600 dp and wider):**
  - one page sits centred at a readable width;
  - with two or more pages, they show side by side as a spread, when each still gets a phone's width.
- **Nothing moves when the window changes.** Rotation, split screen, folding and display-size changes resize icons and rows in place. They never push an icon to another page or delete a gap you left on purpose.
- **Rotation happens in place**, with no black frame, no jump to page 1 and no duplicate dock. Tablets and unfolded phones follow Android's rotation lock. Phones stay upright, as on iPhone.
- **Your place survives.** If Android recreates Home, your page, open folder, Search text, the App Library and edit mode are back on the first frame.
- **Readable columns.** The App Library, Search and Control Center keep readable columns on wide screens.

## Foldables

- Glint reads the fold from Android's own window extensions, the same library Jetpack WindowManager uses.
- **Book posture:**
  - The gap between two pages sits exactly on the fold, and the pages lean very slightly toward you, with a soft shade at the spine.
  - Folders and Today stay on one side of the crease.
  - Where the hardware reports a hinge angle, the lean and the shade follow it.
- **Tabletop posture:** the upper half shows the time and Now Playing; Play and the dock sit below. It crossfades in and out, and Control Center still pulls down.
- Folding and unfolding keep your page. A single page stays centred instead of jumping aside.

## Layout & motion

One sheet holds:

- theme and icon style;
- icon size and names under icons;
- rows;
- motion and how apps open;
- touch feedback.

Each change shows live on your Home behind the sheet.

- **Cancel**, or closing the sheet any other way, puts everything back exactly. **Done** keeps it.
- Rows you're already using can't be removed by mistake. Options that another choice overrides say why, including to TalkBack.
- **Undo** and **Redo** now sit in the edit bar and take you to the page they changed. **Done** always keeps its full size, even on narrow phones and with large text.

## Wallpaper, like iPhone

- **Choosing a photo opens an editor.** Pinch to zoom, drag to place it, double-tap to start over, tap to hide the controls.
- **Extend** shows the whole photo and fills the rest of the screen from its own edges, softened, so a wide photo or a subject moved lower still fills the screen.
- **Look:** Natural, Black & White or Dim. **Preview** shows your icons and widgets over the photo while you frame it.
- **Set it** on the Home Screen, the Lock Screen or both. **Edit Photo** reopens the original later, framed as you left it.
- **The Wallpaper sheet is two pictures:** Photo and Dynamic (Glint's moving light), the current one checked, with Edit Photo and New Photo underneath. The explanation pop-ups are gone.

## Words read on any wallpaper

- Over a bright or colourful photo, widget glass darkens and calms the colour behind the words, as on iOS; over dark parts it stays clear.
- Text is solid white and grey, so it no longer takes on the wallpaper's colour.
- Glass that can't see the wallpaper (one set outside Glint) is dark smoked glass instead of a nearly clear one.

## Search finds Glint itself

- Type a few letters of a setting, such as "dock", "reduce" or "wallpaper", and Glint opens at that setting.
- Results update without rebuilding on every keystroke. Apps you've renamed still match their original names.
- Return searches the web when nothing on the phone matches.

## Now Playing tells the truth

- Without notification access, Now Playing says so and offers **Turn on**. When Android greys out that switch for apps installed from a file, Glint explains Android's **Allow restricted settings** step.
- Previous and Next appear only when the player supports them.
- Control Center and the Live sheet follow the player while they're open.
- Play resumes your last player even without access, and it never pauses something Glint can't see.
- A track change no longer bounces the island or vibrates.

## Smoother

- **Tilt:**
  - one tilt sensor drives both the background light and the glass, at a calmer rate;
  - glass stops re-shading while you hold the phone still.
- **Sun position:** computed once a minute instead of every frame.
- **Returning to Home:**
  - background work runs after the first frame; on the test emulator a warm return dropped from 390 ms to 109 ms (an emulator figure, not a phone measurement);
  - with notification access off, the return makes no extra system calls before that frame;
  - a wallpaper changed outside Glint is ready before you come back.
- **Weather:** skies redraw only as fast as they move.
- **Battery saver:** app opening and closing motion stays; only ambient effects are stilled.

## Fixes

- Choosing **Glint Glass** icons no longer crashes Home. Before, the crash could make Android stop using Glint as Home. This bug was present before 1.5.
- A launch right after unlocking no longer re-dims Home when you come back.
- The live wallpaper no longer develops from black after the phone sleeps inside an app.
- Today's battery ring no longer refills on every return.
- Opening apps from Control Center and app shortcuts is silent again.
- Glint's own apps start on their dark background instead of a white splash.

## Kept exactly

- Home is clear and stable on the first frame back.
- Graceful grow, Reveal from icon and Instant behave as before; Instant now has no movement at all.
- Opening apps and returning Home stay silent.
- Reduce Motion is kept.
- Samsung silent-navigation setup and its one-time offer are unchanged.
- Glint never changes Android's animation settings.

## Upgrade

Install **Glint-1.5.apk** over the official public edition. Version code 43 follows 1.4.4 (code 42). The package and the public signing key are unchanged, and your layout and saved data stay in place. Android may ask you to choose Glint as Home again.

## Requirements and verification

- Android 12 or later.
- Refracting glass and the liquid touch effect need Android 13 or later.
- Fold and hinge features need a device that reports them through Android's window extensions.

1.5 was checked on Android emulators: a phone, a tablet, and a foldable that reports its fold. It has not yet been checked on a physical tablet or foldable. See [verification](VERIFICATION.md).
