# Glint 1.3.1 — One continuous app opening

Glint 1.3 could finish expanding a plain icon-colored plate, pause, and then reveal the app in a second animation. This patch starts the app immediately and lets Android animate its ready window from the tapped icon. Home keeps its existing zoom. Glint's own screens no longer add a second centered enlargement over that transition.

- Removes the delayed launch and full-screen placeholder handoff for installed apps and Glint screens.
- Keeps clip reveal, no animation and Reduce Motion behavior.
- Ignores a second launch request while the first is leaving Home.
- Retains 1.3's dock editing, icon packs, widget resizing, weather fallback and separate signed update channels.

## Upgrade

Install the signed Glint-1.3.1.apk over public Glint 1.2 or 1.3. The public package and signing key are unchanged. Layout and data remain in place. Android may ask you to choose Glint as Home again after an update. Development builds signed with another key cannot upgrade a release installation in place.

The updater checks for updates when opened in Settings, downloads the matching signed APK and hands installation to Android for confirmation. The personal edition uses its separately configured private feed; it never installs the public package over the personal one.

The launch regression covers external apps, Glint Calculator and Clock, edge icon positions, repeated returns, clip reveal, no animation and reduced motion on an Android 12 emulator. Emulator evidence does not establish physical 120 Hz frame pacing or every third-party app's rendering behavior.
