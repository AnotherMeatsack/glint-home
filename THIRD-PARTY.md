# Bundled third-party materials

- Inter provides the interface typeface. Its SIL Open Font License is in [OFL.txt](source/assets/licenses/inter/OFL.txt).
- Material Icons glyphs use Apache License 2.0. See [license](source/assets/licenses/material-icons/LICENSE.txt) and [notice](source/assets/licenses/material-icons/NOTICE.txt).
- The Android Mail and Activation libraries are version 1.6.7. Each JAR in [source/libs](source/libs/) contains its upstream legal notices. Their original download locations and SHA-256 hashes are in [dependencies.json](source/libs/dependencies.json). The build also includes the notices in the APK.


## National Weather Service forecast fallback

U.S. hourly and daily forecasts may use the [National Weather Service API](https://www.weather.gov/documentation/services-web-api) when the primary weather service is unavailable. NWS describes this API data as open data free for any purpose.

## Glass shader adaptations

The glass shader structure adapts [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Copyright 2025 Kyant) and [Haze](https://github.com/chrisbanes/haze) (Copyright 2025 Christopher Banes and the Haze contributors), under Apache License 2.0. Glint modifies the rendering for its surfaces, wallpaper sampling, weather tint and motion.

- AndroidLiquidGlass: [license](source/assets/licenses/android-liquid-glass/LICENSE.txt), [notice](source/assets/licenses/android-liquid-glass/NOTICE.txt).
- Haze: [license](source/assets/licenses/haze/LICENSE.txt), [notice](source/assets/licenses/haze/NOTICE.txt).
