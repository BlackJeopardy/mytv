# MyTV

A calm, lightweight Android TV launcher: Home, Apps, Inputs and Quick Settings, a background that follows
the season and the sun, live weather effects, seasonal themes, a daily quote, and a matching screen saver.
Kotlin with plain Views and no third-party libraries. Minimum API 26 (Android 8.0). Built and tested on a
2016 Sony Android TV (dual-core ARM), so it stays light.

![Home](docs/screenshots/home.png)

| Screen saver | Inputs |
|---|---|
| ![Screen saver](docs/screenshots/screen-saver.png) | ![Inputs](docs/screenshots/inputs.png) |
| **Quick Settings** | **Weather: snow** |
| ![Quick Settings](docs/screenshots/quick-settings.png) | ![Snow](docs/screenshots/weather-snow.png) |

## Features

- **Home**: greeting by time of day (or a holiday or birthday greeting), a daily quote, Favorite Apps (hold OK
  to reorder or remove), and Continue Watching from your Plex server.
- **Apps**: every TV app with its own banner or icon. Hide apps you never use (hold OK → Hide).
- **Inputs**: HDMI ports with drawn device pictures (game consoles, receiver, cable box, PC…); empty ports dim
  and light up when something is plugged in. Rename and pick a device per port. On streaming boxes with no
  inputs of their own, the tab is hidden.
- **Quick Settings** (gear or Menu): opens the TV's own Picture, Sound, Network and Restart screens, plus MyTV's
  options: background, transparency, weather, seasonal themes, location, Plex and favorites.
- **Backgrounds**
  - **Woodland Cottage**: 24 scenes, one set per season (Spring, Summer, Autumn, Winter) plus Halloween week
    (Oct 25–31) and Christmas week (Dec 20–26), each at Dawn, Day, Dusk and Night. Seasons change on the 1st of
    March, June, September and December. Lights flicker and mist drifts; the rest follows the real weather:
    leaves (autumn) and petals (spring) blow down only when it's windy, fireflies come out on dry, calm
    evenings, stars and sunlit dust only under a clear sky, water and snow glint only in sunlight, and snow
    falls only when it's actually snowing.
  - **Mountainous Mist**: 12 wallpapers from midnight to night, timed to your local sunrise, solar noon and sunset
    (or a fixed schedule), with a 0–30 s crossfade. Manual pick and a time-lapse preview included.
  - Drawn color presets, Plex artwork, or your own photo.
- **Forecast**: OK on the temperature by the clock (or Quick Settings → Forecast) opens Now, 3-Day, 5-Day and
  7-Day views with drawn, animated weather pictures. It moves to the next view every 8 minutes; Left/Right switch.
- **Weather effects** over the background from the current conditions: drizzle to storms with lightning, snow,
  fog and soft drifting clouds tinted for the time of day, kept behind the shading so text stays readable. °F and mph.
- **Seasonal themes** that switch on by themselves: Christmas lights, New Year's fireworks, Halloween
  jack-o'-lanterns (3D, candle-lit, drawn in code), Thanksgiving leaves, Valentine's hearts, Fourth of July fireworks,
  plus up to 10 birthdays, an anniversary and one custom celebration. A matching accent color follows the theme.
- **Screen saver** ("MyTV"): by default the same background Home is showing, with a clock, date and temperature;
  Quick Settings → Screen saver can pick any background instead. Every background works: Cottage and Mist follow the
  sun, Time of day follows your photos, Plex artwork becomes a slideshow of Continue Watching, and presets and your
  own photo get the live weather. A few seconds before the TV's screen saver is due, Home slowly fades everything but the background away, so
  the screen saver opens on exactly the same picture; when it ends, Home fades back in.

## Build

Requires JDK 17 and the Android SDK (platform 35).

```sh
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk (shrunk, about 150 KB)
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
```

The release build is signed from a `keystore.properties` file next to `settings.gradle.kts` (never committed):

```properties
storeFile=/path/to/your.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

Without it, the release build is unsigned. Keep your keystore backed up: updates must be signed with the same key.

## Install on a TV

Turn on Developer options and network (or USB) debugging on the TV, then:

```sh
adb connect <tv-ip>:5555
adb install -r app/build/outputs/apk/release/app-release.apk
tools/push-artwork.sh <tv-ip>:5555        # copies the Mist and Woodland Cottage pictures
```

Installing never changes your Home screen or screen saver. To try it, open **MyTV** from the TV's app list.

**Make it the Home screen** (shows a confirmation on the TV):

```sh
adb shell am start -n tv.mytv/.MainActivity --es home_role enable
# undo: --es home_role disable
```

If the TV still opens its stock launcher, choose MyTV in the TV's Home app setting, or disable the stock
launcher package for your user with `pm disable-user` (re-enable it with `pm enable`).

**Choose the screen saver** in the TV's Settings → Screen saver, or:

```sh
adb shell settings put secure screensaver_components tv.mytv/.CottageDream
```

## Remote

| Key | Action |
|---|---|
| D-pad / OK | Move and open |
| 1–9 | Open that favorite (1 = the first in Favorite Apps), from Home or straight from the screen saver |
| Hold OK | App or favorite options (move, remove, hide, app info) |
| Up from a page's first row | Back to its tab |
| Menu, or the gear | Quick Settings |
| Back | Home; Back again goes to the first favorite |

## Your own pictures

Pictures live on the TV in `Android/data/tv.mytv/files/backgrounds/`:

| Background | Files |
|---|---|
| Woodland Cottage | `cottage-<spring\|summer\|autumn\|winter\|halloween\|christmas>-<1..4>.jpg` (1 Dawn, 2 Day, 3 Dusk, 4 Night) |
| Mountainous Mist | `mist-01.jpg` … `mist-12.jpg` (Midnight … Night) |
| Time of day | `tod-1.jpg` … `tod-6.jpg` (early morning, morning, afternoon, sunset, late evening, night) |
| My own photo | `../background.jpg` |

1920 × 1080 JPEGs work best. The Cottage animation finds lights, highlights and sky by color, so it adapts to
new scenes by itself.

## Privacy

Everything is stored on the TV. MyTV talks only to:

- **Open-Meteo** for weather and for looking up a ZIP code or city (no key, no account);
- **ipapi.co / ipwho.is** to estimate the TV's town for weather, unless you enter a place yourself;
- **plex.tv** and your own Plex server, only after you link Plex with a code at plex.tv/link.

No analytics, no ads.

## Artwork

The Mountainous Mist and Woodland Cottage pictures in `artwork/` were made for MyTV. Everything else (icons,
device pictures, effects, decorations) is drawn in code. Code and artwork are under the [MIT License](LICENSE).
