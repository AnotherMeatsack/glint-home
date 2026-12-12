# Glint privacy

You can use Home, app search and the widget stack without a Glint account or optional Android permissions. App search matches installed apps and Glint’s own settings on the device as you type. Choosing **Search the web**, or pressing Return when nothing on the phone matches, opens a web search with what you typed. Glint includes no advertising or analytics SDK.

| Feature | Information used and who receives it |
|---|---|
| Home and Screen Time | Glint lists launchable apps and stores your layout locally. Optional usage access lets it show time spent in apps and suggest apps. |
| Weather and daylight | The forecast uses Open-Meteo. Without location access, Home sends the coordinates of a reference city for your time zone. If you enable location, it sends coordinates rounded to 0.1° (roughly 10 km). Android’s geocoder may receive the rounded position to look up a place name. Searching for a city in Weather sends the typed place name to Open-Meteo. Daylight’s sun times use the time-zone reference locally. |
| Calendar and Mail | Calendar access lets Glint display events from calendars already on the device. If you connect iCloud, Glint contacts Apple to sync the calendars or mail you choose. Mail you send goes through Apple to its recipients. Your app-specific password is encrypted on the phone. |
| Live notifications | Optional notification access lets Glint display app names, notification text and media controls. If you select Reply, Android passes the text to the originating app for delivery. When no player is connected, Play sends Android’s standard media-play key, which Android delivers to the app that last played music; Glint reads nothing back. |
| Now Playing | The widget uses the track title, controls and cover from Android’s media session. Its default animation follows playback without audio access. **Live audio for Apple Music** is off by default. Enabling it asks for Android microphone permission to read frequency levels from the mixed audio output. That mix can include other apps. Glint does not open the microphone input. It uses levels locally only while the widget is visible and Apple Music is playing on the phone. It saves and sends no audio or levels. Turn the switch off in the waveform menu to stop access. |
| Accessibility and chat mirroring | The optional Edge service uses window layout to position the island and can scroll the foreground app when you tap it. The public build starts with chat mirroring off. Enabling chat mirroring lets the service read visible conversation titles and messages in the two supported chat apps. Turning it off clears the mirror cache. Replies you separately choose to keep have their own delete control. |
| Workspace and connected services | Glint stores drafts and saved replies on your phone. An optional paired Mac can share task titles, status and weekly usage. Sending a request through the Mac passes it to its configured service. Sending from the phone passes your request and any selected source text to the external provider you choose. Opening an installed chat app hands the request to that app. |
| Glint Browser and News | Opening websites, searching the web and refreshing news contacts the selected sites, search engine or feed publishers. Glint Browser can request a site icon from the site or DuckDuckGo. Choosing page translation passes the URL to Google Translate. |
| Photos and Watch | Photos uses Android media access to show the images you grant. Sharing hands the selection to the app you choose. Optional watch pairing exchanges supported updates and actions with your paired watch over Bluetooth. |

Android can back up eligible app settings according to your device settings. Glint excludes its connected-service credentials, mirror cache, workspace drafts and exchange files, and watch pairing preferences from Android app backup and device transfer. You can review permissions in **Android Settings → Apps → Glint**. Notification access, usage access and accessibility have their own Android settings.


## App updates

Opening Settings → Glint updates checks a small update manifest on GitHub Releases. Downloading an update contacts GitHub and its release CDN. No account credentials, app list, Home layout or personal media are included in the request. The updater verifies the APK download, package name, version and installed signing key before opening Android’s installer. Updates are installed only after you confirm in Android. Home gestures do not show update popups.


When the primary weather provider is unavailable, U.S. forecasts can fall back to the National Weather Service. That request contains the same coordinates rounded to about 10 km. City-search results and forecasts are cached; city-search requests are canceled when superseded. The fallback displays only the hourly/daily forecast information it supplies.

## Wallpaper and glass

Choosing a photo through Glint uses Android’s photo picker, sets the framed image as the wallpaper, and stores a cropped copy in the app’s private files so the glass can refract it. So that **Edit Photo** can reframe it later, Glint also keeps the original photo and its framing in its private files. Glint does not upload either. Changing the wallpaper outside Glint invalidates the stored copy for rendering; the glass then uses a dark fallback. Glint does not ask for file access to read a wallpaper set elsewhere. If you have granted All-files access in Android Settings yourself, Glint uses it only to read the current wallpaper. The stored copy and the original photo are excluded from Android cloud backup and device transfer. Touch and S Pen positions used by the glass animation stay in memory and are not sent to a service.

## Navigation feedback setup

On Samsung phones, Glint reads the Navigation gestures vibration switch to show its current state. Setup opens Android’s System vibration page; Glint does not write this protected setting or request extra system-settings access for it. Android applies the choice across the phone. The one-time offer and pending review are stored on the device, excluded from cloud backup and device transfer, and are not sent to a service.
