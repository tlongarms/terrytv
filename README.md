# TerryTV - M1 (Watch)

Android TV app for live TV from Dispatcharr's Xtream Codes output. Spec: "IPTV TV App - V1 Spec".

## What M1 does

- Settings > Server: Dispatcharr address, username, XC password, Test and save (S1).
- Opens instantly from the device cache; channels refresh in the background only when older than 6 hours or when you press Refresh channels now (A1). The header shows "Updating…" while it runs.
- Home: category rail with counts, channel list per category, info panel (H1, H4).
- Player: full screen playback, info banner, Channel + / - to zap, Up / Down for the side channel list, Back for the previous channel and Back again for Home (P1, P2).
- Number entry anywhere outside Settings: type digits, it switches after 2 seconds or on OK (P3).
- Display names are cleaned (quality tags, snowflakes and superscript HD removed).

Not yet: guide and now/next, preview (M2), favourites (M3), grid guide and reminders (M4).

## 1. Dispatcharr: give your user an XC password

Users > edit your user > API & XC tab > set an XC Password > save.
Check it in a browser:
`http://192.168.1.3:9191/player_api.php?username=YOURUSER&password=XCPASS&action=get_live_categories`
You should see a JSON list of your groups.

## 2. Build in Android Studio

1. Install Android Studio (Ladybug 2024.2 or newer).
2. File > Open > choose this `TerryTV` folder.
3. Let Gradle sync. It downloads Gradle 8.9, the Android plugin and the libraries. If Studio offers to upgrade the Android Gradle Plugin, it is safe to accept.
4. If sync or build fails, copy the first error from the Build window and send it to Claude.

## 3. Install on the Fire TV Cube

1. On the Cube: Settings > My Fire TV > About > select the device name 7 times to unlock Developer options.
2. Settings > My Fire TV > Developer options: turn on ADB debugging and Apps from Unknown Sources.
3. Find the Cube's IP: Settings > My Fire TV > About > Network.
4. In Android Studio's Terminal: `adb connect <cube-ip>:5555` and accept the prompt on the TV.
5. Pick the Cube in the device menu and press Run.

The app appears in Your Apps & Channels as TerryTV.

## 4. First launch

Settings opens. Enter:
- Server address: `http://192.168.1.3:9191`
- Username: your Dispatcharr user
- XC password: the one from step 1

Choose Test and save. Home opens and channels load once; after that the app opens from the cache.

## Notes

- Talks only to Dispatcharr over plain http on your LAN (cleartext is allowed in the manifest for this).
- The XC password is stored in app-private storage; encrypted storage is a later item in the spec.
- Fonts are the system default for now; IBM Plex can be bundled later.
