# Glint for Android

![Glint Home on an Android phone](media/cover.jpg)

If you moved from iPhone to Galaxy and still reach for Spotlight or swipe all the way to your App Library, Glint gives those gestures a home on Android. Pull down to find an installed app, carry a handful of icons to a new page, or swipe past your last page to browse folders. Your Android apps open with their own data.

**[Download Glint 1.5.5 for Android](downloads/Glint-1.5.5.apk)** · **[Watch the gesture demo](media/glint-demo.mp4)** · [What access does Glint use?](PRIVACY.md)

**New in 1.5.5** · The Now Playing widget picks up colors from the album cover. Translucent ribbons lift as playback starts and drift to rest on pause. [Watch Flow and Spectrum](media/music-motion.mp4) in a silent preview with sample artwork.

Tap the waveform in Now Playing to choose **Flow**, **Spectrum** or **Off**. The choice applies on Home and the widget page. Enable notification access so Glint can follow a player. Playback motion works without microphone permission. To follow the levels of local Apple Music playback, enable **Live audio for Apple Music** in that same menu. A green dot means Glint is receiving a signal. See [audio and privacy](PRIVACY.md) for details.

On Android 13 and later, folders, the dock and widgets bend the wallpaper under your finger. Android 12 keeps the translucent fallback. Select a wallpaper through Glint to see the full effect.

See the [release notes and upgrade instructions](RELEASE-NOTES.md).

## Try it on your phone

1. Use an Android phone running **Android 12 or later**. On GitHub, open the APK link above and select **Download raw file**. Open the downloaded APK. Android may ask you to allow installs from that browser or file manager. You can turn that permission off again after installation.
2. Open **Glint** and tap **Try app search**. Type the name of an app already on your phone. You can try the launcher before choosing a default.
3. To keep it, hold an empty spot on Home, open **Settings → Set Glint as home screen**, and select Glint in Android. Your first page uses apps installed on your phone. The screenshots below show an emulator with a few more apps pinned.
4. To return to Samsung’s home screen, open Android **Settings → Apps → Choose default apps → Home app → One UI Home**. On other devices, search Android Settings for **Home app** and choose your previous launcher. Its layout is kept separately.

## Your widget stack

A fresh install starts with Today, Weather, Notifications, Now Playing, Light and Focus. Drag the handle to the right of the card to switch widgets. Hold an empty spot on Home and tap **Widget** to add, remove or reorder cards, including widgets offered by your installed apps. Calendar, notification and other optional access can be enabled when you want those features.

Slide directly along the widget dots to select a card. Hold a widget and choose **Edit Stack** to drag widget names into order. Pinch inward on Home, or hold an empty spot and tap **Pages**, to see miniature pages. Drag previews to reorder, use the checkboxes to hide or show pages, and tap a preview for deletion or navigation. At least one page stays visible.

## Gestures to try

| From | Gesture | Result |
| --- | --- | --- |
| Home | Pull down below the widgets, type an app name, then hold the result and slide it out | Place the app wherever you lift your finger. Try searching for “Safari” to find your Android browser. |
| An app on Home | Hold and start moving it. Keep the first finger down and tap other icons with a second finger. Pause at the side of the page. | Carry the group across pages and release to place it. |
| The App Library page | At the top, pull down to reveal Search and its keyboard. Reverse a short pull to cancel. Swipe up on a short results list, or tap Cancel. | Return to the page of folders. A swipe that starts below the top scrolls the page. Inside a folder, swipe to browse its apps. |
| The top widget | Scroll inside a list to read its contents. Drag the side handle to move between widgets, or tap a dot. Drag a card directly when its content fits. | Move between cards without losing your place inside a list. |
| The last app page | Swipe left slowly, pause midway, then move back | The Library slides in with its folders already in place. Tap a full-size icon to launch an app, or tap a folder’s background to open it. |

| Home | App search | App Library |
| --- | --- | --- |
| ![Weather card and pinned apps](media/home.jpg) | ![A local search for Notes](media/search.jpg) | ![Apps grouped into Library folders](media/library.jpg) |

### Find an app without losing your place

| Open your folder | Pull down and type | Browse a Library category |
| --- | --- | --- |
| ![Everyday Home folder with four apps](media/everyday-folder.jpg) | ![Search for Clock from the Library page](media/library-page-search.jpg) | ![Expanded Utilities folder with its app labels visible](media/library-utilities.jpg) |

[Watch the Library page search and return gesture](media/library-page-search.mp4).

## What carries over

Glint uses the apps already installed on your Android phone. You arrange your new pages yourself. For existing iCloud calendars, the optional iCloud connection takes an Apple app-specific password. Home and app search work without signing in. Android controls system navigation, the lock screen, notifications and installation.

The optional Mac companion is outside this Android download.

## Keep your arrangement

To change the wallpaper, hold an empty spot on Home and tap the picture button, or search for **Wallpaper**. Pick **Photo** or **Dynamic** (Glint's moving light). **New Photo** opens an editor: pinch to zoom, drag to place, **Extend** to show the whole picture with the screen filled from its edges, **Look** for Natural, Black & White or Dim, and **Preview** to see your icons over it. Then set it on the Home Screen, the Lock Screen or both. **Edit Photo** reopens it later, framed as you left it. A photo chosen through Glint is stored on the phone so the glass can refract it. A wallpaper set outside Glint, or another app's live wallpaper, gets dark smoked glass instead.

Swipe across icons to turn Home pages, including while editing. To move an icon, hold still on its artwork until it lifts, then drag it between Home and the dock or sideways to reorder the dock. Neighbors make room as you drag. An empty dock accepts apps; a full dock keeps your layout unchanged. Moves are recorded without pop-up bars or drag coaching: **Undo** and **Redo** sit in the edit bar while you rearrange, and Settings → Undo & backups keeps the history.

Hold any dock icon and choose **Change Dock App** or **Edit Dock**. **Settings → Dock apps** also lets you add, replace, remove and reorder up to five apps. Dock edits persist across restarts and support layout Undo and Redo. Removing every dock app leaves the dock empty; Reset dock restores the defaults.

**Settings → Icon pack** lists installed ADW / Nova-compatible packs. Standard `appfilter.xml` mappings and daily calendar icons are supported. Pack artwork appears on Home, the dock, Search and the App Library; unmatched apps retain Glint icons and individual photo icons take priority. Dynamic clock layers and pack-generated fallback masks are not applied. Glint icons restores the built-in appearance.

Hold an empty spot on Home and open **Settings → Undo & backups**. Undo or redo recent arrangements, or save a Home backup in Files. Restoring a backup shows a confirmation and keeps your previous arrangement in Undo. Backups include pages, folders, dock and app labels; widget connections, custom icon images, accounts and app data are separate.

**Settings → Layout & motion** changes theme, icon style, icon size, names under icons, rows, motion, how apps open and touch feedback, with your Home live behind the sheet. **Cancel** (or any way of closing it except **Done**) puts everything back. Touch feedback offers Off, Subtle (the default) and Standard and honors Android’s touch-feedback setting; opening apps and returning Home are always silent.

## Tablets, landscape and foldables

On screens 600 dp and wider, Home shows one page centred at a readable width, or two pages side by side when each still gets a phone’s width. Rotation, split screen, folding and display-size changes resize icons and rows in place; they never move an icon to another page or change your saved layout. On foldables that report their fold through Android’s window extensions, the gap between two pages sits on the fold, book posture leans the pages slightly with a shade at the spine, and tabletop posture shows the time and Now Playing above the fold with Play and the dock below.

## Silent navigation on Samsung

First-time setup includes a **Set up silent navigation** action. Existing Samsung users with navigation vibration enabled see a one-time card after updating. It opens **System vibration**, where you turn **Navigation gestures** off. This affects Home, Back and Recents gesture vibration across the phone.

Samsung protects this switch, so Glint cannot silently change it. Glint checks the setting when you return. Phones already set to silent skip the update card. You can revisit it in **Glint Settings → Navigation gesture feedback**. Choosing **Keep current feedback** dismisses the offer without repeating it. Other brands keep their Android navigation behavior.

## Updates

Open **Glint Settings → Glint updates** to check GitHub Releases, download a verified update, and open Android’s update installer. Android may first ask you to allow Glint to install updates. Your existing layout and app data stay in place. There are no update popups while you use Home.

## Build and verify

Install **JDK 17 or later**, Android SDK **Platform 36** and **Build Tools 36.1.0**. The shell build also uses Bash, Python 3 and zip. Set `ANDROID_SDK_ROOT` and `JAVA_HOME`, then run `bash source/build.sh`. Your locally signed development APK appears at `source/build/Glint.apk`. A development key signs only your own builds. For a release signed with your own key, set `GLINT_KEYSTORE` and export `GLINT_SIGNING_PASSWORD` before running the same command.

On macOS, run `shasum -a 256 -c SHA256SUMS` from the extracted kit. On Linux use `sha256sum -c SHA256SUMS`. The release signer fingerprint, device checks and capture details are in [verification](VERIFICATION.md). The [bundled notices](THIRD-PARTY.md) cover third-party assets and libraries.

## Give feedback

For a gesture problem, include the phone model, Android version, system font size, refresh rate, and the exact movement that failed. A short recording of a test layout helps. Check recordings for notifications or other private content before sharing them.

For geometry, motion and isolated layout-recovery regression checks, run `bash source/tests/check-library.sh emulator-5554` after building. `bash source/tests/check-adaptive.sh emulator-5554` checks resizing, rotation, recreation and forced folds against your saved layout, and the Layout & motion sheet. Substitute your disposable emulator’s serial. The test compares the rendered folder silhouette against a scaled app icon and exercises a slow, reversible entrance. If you have an earlier private-preview APK of the public edition, Android may prompt you to choose your Home app again after upgrading. Re-enable any optional Glint services you used in that preview.

For the clear-glass shader, touch cancellation, public defaults and synthetic wallpaper check, run `bash source/tests/check-glass.sh emulator-5554` after building. This check changes only the disposable emulator’s wallpaper and saves Home and Library screenshots in the test app’s external files.

Run `bash source/tests/check-navigation.sh emulator-5554` for welcome, one-time upgrade guidance, dismissal and already-silent checks on a disposable emulator.

The editable [Blender scene and demo sources](showcase/README.md) are included.

Source is included for inspection and local builds. A license for Glint's own source has not yet been selected; the third-party components retain their listed licenses.
