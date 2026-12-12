# Glint verification history

## Version 1.5.6

Android 13 emulator checks passed for Now Playing including Halo and app toolbar gestures. Visual checks use synthetic music. Hardware audio response and refresh rate were not measured.

## Version 1.5.5 music and glass

All checks below ran on a disposable Android 13 emulator. The development APK and the signed public APK had identical app payloads. Their signatures differ.

- The music suite passed 78 checks covering Flow, Spectrum, the widget page, off-screen behavior and the transition back to rest. A fixed-step test exercised play, pause and interrupted motion at simulated 30, 60, 90 and 120 Hz.
- A separate run passed 46 checks using generated tones, a local media session and a simulated remote route. The Android output visualizer returned a signal. The [silent preview](media/music-motion.mp4) uses Android views, a captured glass background, sample artwork and fixed time steps. It does not measure frame pacing or establish Apple Music compatibility on any particular phone.
- Clock, the Photos tab bar and the shared toolbar handlers passed 35 gesture and feedback assertions. These exercises cover the targeted controls, including cancellation and Reduce Motion. They do not exercise every screen in each app.
- Glass and weather passed 41 checks, folders 40, and launch and return 297 across 12 launches. Adaptive layouts, appearance, navigation setup, Library, layout history, icon packs, dock drag and stack resizing also passed.
- Installed 1.5.2 from GitHub, wrote marker preferences, then installed the official 1.5.5 APK in place. The markers survived, the installed APK matched the release checksum and Home launched. A separate fresh install displayed the welcome sheet.

## Version 1.5.2 clear glass and iPhone motion

- **Glass** (Android 13 emulator, bright green photo wallpaper): the widget, Search and dock are clear glass that shows the photo, all matching, with light words readable through their shadow.
- **Motion:** the opening and the return were matched frame by frame to an iPhone screen recording. The launch regression now expects one landing on return (small, blurred and dimmed at first) that ends full size, sharp and undimmed within half a second; it passes with 297 checks. Emulator recordings confirm the blur on opening and the landing; smoothness at 120 Hz still needs a phone.
- **Every public check script passes on this build:** glass 20, adaptive 38, Layout & motion 51, navigation 31, Library and layout history, dock icons 34 + 3, dock drag 222, stack resize 25 and launch 297.
- **Upgrade:** the official 1.5.1 → 1.5.2 upgrade is checked with the release key when the release is signed.

## Version 1.5.1 glass consistency

On an Android 13 emulator with a bright green photo wallpaper, the dock, Search, the edit bar's buttons and the App Library folders now match the widgets' dark glass. Every public check script was run again on this build and passes: glass 20, adaptive 38, Layout & motion 51, navigation 31, Library and layout history, dock icons 34 + 3, dock drag 222, stack resize 25 and launch 283. The official 1.5 → 1.5.1 upgrade is checked with the release key when the release is signed.

## Version 1.5 adaptive checks

Everything below ran on Android 13 (API 33) arm64 emulators with a software GPU. Nothing in 1.5 has yet been checked on a physical tablet or foldable, and emulator timings are not phone measurements.

- **Adaptive layout (`check-adaptive.sh`, 38 checks).** Resizes one Home through tablet portrait and landscape, a short wide window, an unfolded size and back to a phone. After every shape and after a recreation it compares the saved layout value by value. It also checks that no icon is hidden or moved, that Home is never recreated by a resize, that the spread matches the window, that your page survives, and that Search text and an open panel survive a resize and a recreation. A forced fold must fall inside the spread's gap.
- **Layout & motion (54 checks).**
  - Each choice shows live, and Cancel restores every preference exactly, including after a Motion change and after closing the sheet with Back.
  - Done keeps the choice.
  - Rows below those in use are never applied, and Apps open is announced as unavailable under Reduce Motion.
  - Done keeps its full size with Redo showing, and edit-bar Undo restores pages.
  - Search lands on the setting it found.
- **Launch and return (283 checks)**, **silent-navigation setup (31)**, **glass release (20)**, **App Library motion and layout history**, **dock icons (34 + 3 after restart)**, **dock drag (222)** and **stack resize (25)** all pass on the public build.
- **Foldable emulator (Pixel Fold definition):**
  - fold, unfold, book and tabletop postures were exercised with the hinge-angle sensor;
  - the gap sits on the reported fold;
  - a single page stays centred;
  - folders, the App Library, Search and Today keep to one half in book posture.
- **Android 13 window extensions:** their fold listener can throw during posture changes. Glint now waits for the first device-state report before it registers, so this doesn't happen; if it still does, Home keeps running instead of crashing. In 40 hinge cycles, including a process restart, there were no crashes; before this change, about one cycle in 6–10 crashed.
- **Upgrade:**
  - 1.4.4 (code 42) to 1.5 (code 43), both signed with the same development key, kept every saved value identical: 20 values, with one new rows value added.
  - The official release-key upgrade is checked when the release is signed.
- **Privacy:** the export audit passes. The public kit's identifier profile matches 1.4.4. The private edition, the car edition, owner settings, keys and private feeds are not included.

- **Wallpaper editor and legible glass** (Android 13 emulator, by hand):
  - opened from New Photo and from Edit Photo, which restored the framing exactly;
  - Extend on a wide photo and on a photo dragged down, Natural, Black & White and Dim, Preview on and off;
  - Set Home Screen, Set Lock Screen and Set Both;
  - switching between Photo and Dynamic in the Wallpaper sheet;
  - widget text on a bright green photo, compared with 1.4.4.

  Pinch zoom wasn't exercised, because the emulator has no multi-touch input. Every public check script was run again on this build and passes, with Layout & motion at 51 checks on a fresh emulator: the build without these changes also gives 51 there, as the row check only runs with more than four rows in use.

Not yet checked:

- an Android 12 emulator;
- physical tablets and foldables;
- 120 Hz frame pacing on a phone;
- One UI's own gesture and wallpaper behaviour with 1.5.

## Version 1.4.4 setup and motion checks

Samsung’s navigation-gesture vibration was observed under the system launcher while its switch was enabled. Disabling that specific switch produced the user’s accepted silent return. A normal app process could read the switch on the S25 Ultra. Samsung rejected an unchanged-value write even with temporary Modify system settings access; that diagnostic access was restored afterward. The product therefore guides the owner to Android Settings and verifies the resulting state. It never silently writes this setting or claims a change before reading it back.

Setup checks cover the first-install action, the one-time existing-user offer, dismissing without repetition, an already-silent device, an unknown switch, a different phone brand, phone-wide effect disclosure, and clearing a pending Android-settings review. Home return and animation checks cover opacity, blur, scale, duration and visible movement, external/internal launches, clip reveal, Instant and Reduce Motion.

The public release must retain its existing signer, preserve preferences during an official upgrade from 1.4.2/code 40, and match installed APK bytes. Privacy checks inspect source and nested APK/JAR/ZIP contents. An extracted-kit rebuild must match all unsigned APK payload entries. Public and personal editions remain separate. The private build is checked on the S25 Ultra; subjective timing remains device- and owner-dependent.


## Version 1.4.2 return correction

The old return path failed the new first-resume check because Home was still dimmed. The fix restores launch state before refreshing apps or cards, removes the return focus spring, restores badges immediately, and keeps the underlying screen opaque during Glint activity close transitions. Returning with Home closes launcher overlays immediately. Unlock arrival and ordinary overlay interactions retain their own behavior.

The release is checked on Android 12 and Android 13 disposable emulators using the first-resume checks, external and internal app returns, alternative launch styles, Reduce Motion, and the clear-glass regression. The official public 1.4.1/code 39 to 1.4.2/code 40 upgrade must preserve saved app preferences, match the installed APK bytes and retain the existing public signing certificate. Source, APK and ZIP privacy scans exclude the personal edition, signing keys and private feed configuration. An extracted-kit rebuild must match all unsigned APK payload entries. Emulator assertions do not establish physical-device frame pacing or the feel of Samsung’s system gesture.


## Version 1.4.1 release checks

The public export uses `dev.glint.launcher`, version 1.4.1/code 39, with personal defaults disabled. Source, documentation, APK/JAR entries and the release archive are scanned for owner identifiers, local paths, private network endpoints, credentials and key material. Only allowlisted Android files, public documentation and existing emulator showcase media are exported. The Mac companion, private Git history, physical-phone captures, signing keys and private updater configuration are excluded.

On fresh Android 12 and Android 13 disposable emulators, launch regression checks passed 84 assertions across 12 launches and returns per device. Library geometry/motion and isolated layout recovery passed. Dock/icon checks, 222 drag assertions and 25 widget-resize assertions passed on both versions. The Library test now reads the fallback geometry from its glass surface; the launch test waits for the return spring to settle instead of assuming a fixed delay. Gesture checks use asynchronous UI Automation input so Android 13 wallpaper windows and rendering waits do not retarget or stretch the injected gesture.

The glass check verifies the public edition and update feed, API-level fallback, actual shader drawing, scaled sampling, touch effect activation/cancellation, and photo selection through the wallpaper pipeline. Android 13 Home and Library screenshots use a synthetic abstract wallpaper on the emulator. These checks do not establish physical S Pen feel, sustained 120 Hz frame pacing or battery life.

The official 1.3.1/code 38 to 1.4.1/code 39 upgrade is checked on Android 12 and Android 13 with saved app preferences. The installed APK must match the signed release artifact. A separate build from the extracted kit is compared entry by entry with the release APK, excluding signing metadata.

The original screenshot gallery and gesture video below predate the clear-glass update. They continue to document gestures rather than the latest glass appearance.


## Release signature

Version 1.5 uses the existing public release key and version code 43. Version 1.4.4 used code 42. Version 1.4.2 used code 40. Version 1.4.1 used code 39. Version 1.3.1 used code 38. Version 1.3 used code 37; the public 1.1 preview used code 13.

- Signer certificate SHA-256: `e379040bd76420b2b20c0486f0e968ed989beeb632a44ae87a28e251dd86e297`
- Check it yourself: `apksigner verify --print-certs downloads/Glint-1.5.apk`
- Check the files in this kit: `shasum -a 256 -c SHA256SUMS` (macOS) or `sha256sum -c SHA256SUMS` (Linux)

If you build from source without the release key, your APK gets your own development signature. Android will then ask you to uninstall the official build before installing yours.

## Devices

| Device | Android | What was checked |
| --- | --- | --- |
| Galaxy S25 Ultra (SM-S938U) | 17, One UI, 120 Hz | Personal edition installed in place. Recorded Library entry, scrolling, return and original grid placement. Earlier builds supplied the physical widget and carry evidence. |
| Android emulator (arm64) | 12 (API 31) | Browser download, installer, first launch, app search, default Home switch and switch back |
| Android emulator (arm64) | 13 (API 33) | Screenshots and demo captures, clean install, upgrade from 1.1, `LibraryMotionCheck` |

## Automated check

`source/tests/check-library.sh <emulator-serial>` builds and runs `LibraryMotionCheck` and `HomeHistoryCheck` on a disposable emulator. It:

- samples the App Library reveal in both directions, confirming that folder cards and icons keep their size and opacity throughout the swipe,
- compares the large folder outline to an app icon scaled to the same size (same corner curve),
- runs with Android animations both on and off,
- exercises grouped undo/redo, persisted history, backup round trips, malformed backup rejection, bounded history and preservation of unrelated account settings using isolated test preferences.
- checks horizontal-swipe ownership against a scrolling child, vertical direction locking, held drags, deliberate reversals and tiny release corrections.

Glint 1.2 passed it on the Android 13 emulator: `result=passed`, `animated=true`.
It also passed with animation disabled: `result=passed`, `animated=false`.

## Candidate review

On Android 13, a clean install offered search before the default-Home prompt. Both directions of the system Home chooser were exercised. Android Files created a JSON backup in Downloads. Selecting a changed backup previewed it, canceling left the arrangement alone, and confirmation applied the change. The restored state and its Undo survived a force-stop. A separate gesture test created a folder, restarted the launcher and opened it to verify both original apps. The Today shortcuts opened Android Messaging and Camera on this emulator.

Android touch exploration exposed the Library search field and Close Library to accessibility focus. Opening Library hid the underlying Home Search. Activating Close returned to a reachable Home Search. Spoken TalkBack output and a complete reading order still need hands-on review.

## Daylight and weather rendering

With an instrumented Home view on the Android 13 emulator, the Notifications card produced 194 pre-draw callbacks in four seconds before the change and 92 after. The Daylight view was marked dirty 190 and 60 times respectively. For a synthetic cloudy sky, the new driver rendered 30 updates in two seconds with zero requests for high refresh. Covering the weather card with Library and navigating off-page stopped its clock. Returning resumed it, and the wake reveal still completed. Six pairs of hardware-rendered 256 × 512 images matched exactly between the old and new shaders with fixed inputs spanning clear, clouds, rain, storm, snow and fog.

## Switcher refinements

Build 19 adds a temporary Undo control for multi-app placement and Home removals, plus a one-time pickup hint. Persistent Undo remains available in Layout & recovery. A Safari alias result explains whether Android supplied the default browser or Glint found an available browser. Native name matches keep their regular presentation.

Glint-owned scrolling lists and menus share resisted edge travel and a damped spring return. Page transitions, embedded web documents, text editors and Android system screens have their own gesture behavior. Workspace quota meters use the provider’s weekly remaining balance when available. If the paired Mac goes offline, the most recent valid reading is marked saved. The Android kit does not include the Mac service.

## Delivered kit

The ZIP was extracted and its checksums checked. Its Android source built independently; all unsigned APK payload entries matched the release APK. Build timestamps and signing container bytes can differ, so this is not a claim of byte-for-byte reproducible builds. The release-signed APK from the extracted download directory installed and launched on Android 13, and the installed base APK matched its SHA-256. No signing key or password is included.

The packed Blender scene reopened and rendered with its screen image embedded and a relative image path. Local Markdown links and the complete kit, including compressed APK/JAR entries, were checked for private paths, identifiers and key material. The original emulator captures are included in `showcase/captures/`; physical-phone recordings and private test logs are excluded.

## Known limits

- Tested on one physical phone. Different displays, refresh rates and vibration motors may feel different.
- No first-time iPhone switcher has yet installed it without help. Reports from that experience are the most useful feedback.
- Android controls the lock screen, notifications shade, system navigation and app installs. Glint changes only the Home screen.
- Reviewed 160% and 200% system text sizes: the weekday abbreviates without wrapping, both date digits fit horizontally, and date/calendar contents scroll in the fixed-size card when taller than it. AI actions stay visible; previews scroll. This is not complete large-text or TalkBack coverage.
- An older-preview soak stopped on two consecutive-return-swipe assertions after 658 completed iterations. The build 17 signed APK passed 660 consecutive mixed scenarios on Android 13, with 66 runs apiece covering forward and reverse cross-page carry, cancellation, overflow, quick release, secondary-finger movement, duplicate pins, interruption, two consecutive return swipes and a held Library reversal. The reversal had to return to the original icon bounds at the same contact position.
- An intermediate candidate completed 69 scenarios before the icon position differed during an interrupted swipe. A repeat with longer holds reached 119. An attached-view trace measured 5.5 px of column drift at the same injected contact position. In a diagnostic build using direct touch samples, sixteen consecutive instrumented reversals returned to identical measured transforms. The candidate limits direct sampling to Library entrance and applies the latest position once per display frame.
- The earlier exit fix addresses child scroll ownership and tiny lift corrections in velocity estimates. A targeted series passed 20/20 double returns at gaps of 0, 12, 80, 150 and 200 ms (four repetitions each). Fresh, fling and early/late bounce exits also passed.
- Android marked 333 of 789 frames late in a 12.38-second build 17 sample on the S25 Notifications Home page. The build 18 personal edition recorded 44 of 363 in 12.75 seconds and 51 of 375 in 13.28 seconds on the same page. A further 31.29-second window recorded 98 of 900 late frames. The notification contents and rotating status text changed between samples. Earlier build 17 samples had 446/799 and 453/814 late frames. All are short foreground observations with no injected gestures. Finger-to-screen latency, battery life and haptic feel require separate measurements.

The AI card stops its refresh loop while hidden or while Home is in the background. Foreground/background transitions and saved/live status logic were checked without sending messages. These scheduling checks do not establish real-day battery use. Subtle haptic strengths are configured; whether they feel right requires in-hand feedback.

## Capture details

Screenshots and the demo video come from the Android 13 emulator with demonstration apps only. The Blender scene in `showcase/` renders the handset artwork. See [showcase/README.md](showcase/README.md).

The two Library clips and Library still were recaptured during candidate review. The widget segment was recaptured for build 32. The search, pickup and gallery material uses earlier captures. The film demonstrates gestures. Recovery and optional connected workspaces are outside its scope.

Build 21 limits pull-down search to the App Library page of folders. The short Library search recording shows that page, a search for Clock and the return swipe.

## Version 1.3 checks

On Android 12, focused instrumentation checked deliberate icon pickup, Home/dock transfer, full-dock rejection, cancellation, empty dock persistence, press tint cleanup, and Library recovery. Widget resize checks covered supported sizes, app preservation, cancellation, actual corner gestures, widget content redraw and unclipped dock artwork. Launch tests opened Android Settings from five icon positions and verified the expansion completed before handoff. These tests do not establish TikTok rendering performance on every device.

Live Oxnard and Los Angeles searches and forecasts succeeded using the U.S. National Weather Service fallback when Open-Meteo returned a quota error. Search remained available with the forecast worker pool occupied. The fallback supplies hourly and daily forecasts; unsupported details are omitted.

The updater validates package identity, version, SHA-256 and the installed signing certificate before offering the APK to Android's installer. Personal builds use a separately configured private feed and retain their application identity. Android requires the owner's installation permission and confirmation.

## Version 1.3.1 launch correction

The 1.3 baseline failed the new launch regression because the app remained queued behind a separate Home-drawn expansion. A recording showed the icon-colored plate filling the screen before Calculator appeared. The corrected build uses a single Android window animation from the tapped icon, with no placeholder wait. Glint screens respect that supplied entrance instead of applying a second centered enlargement.

On the Android 12 emulator, the new launch check passed 84 assertions across 12 launches and returns: five external-app icon positions, Calculator cold/warm entry, Clock, clip reveal, no animation and Reduce Motion. Home paused 8–20 ms after dispatch in that run; this measures activity dispatch, not first-pixel latency or sustained physical frame pacing. Before/after recordings were inspected.

Re-run against a development-signed exported source with `bash source/tests/check-launch.sh source emulator-5584`. The runner refuses a physical-device serial. It restores its appearance preferences. The older media demonstrates the launcher gestures; its launch animation predates this correction.
