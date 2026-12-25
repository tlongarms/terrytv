# TerryTV for Windows

The PC version of TerryTV. It is built from the TV app's own code in `../app` for everything except
the screens and the video player, so fixes to channels, guide, films, series and recordings reach both.

- `src/main/kotlin/uk/terry/terrytv/pc`: the window, screens and player (mouse and keyboard)
- `src/main/kotlin/shim`: small stand-ins for the few Android classes the shared code uses
- Video is played by [mpv](https://mpv.io) (`libmpv-2.dll`)
- Settings, favourites and saved lists: `%APPDATA%\TerryTV`. Faults: `error.log` in the same place.

It is a separate Gradle project: building the TV app does not touch it, and the other way round.

## Run from source

    gradle run          (JDK 21; libmpv-2.dll on PATH on Windows, libmpv installed on Linux)
    gradle test

Useful switches, as `-D` options to Java: `terrytv.data=FOLDER` (use other settings), `terrytv.quiet=1`
(no check-ins or Issue Log entries), `terrytv.debug=1` (print the player's messages), and
`terrytv.mpv=name=value;name=value` (extra mpv options).

## Make the installer

On Linux: `tools/package-windows.sh PARTS`, which writes `build/TerryTV-Setup.exe`. PARTS holds:

- a Windows x64 JDK 21 zip from [Adoptium](https://adoptium.net)
- `mpv.7z`: an `mpv-dev-x86_64` build from [mpv-player-windows](https://sourceforge.net/projects/mpv-player-windows/files/libmpv/)
- `launch4j-3.50.jar`, `launch4j-3.50-core.jar` and `launch4j-3.50-workdir-linux64.jar` from Maven Central (`net.sf.launch4j`)
- `lib/`: `xstream` 1.4.20, `mxparser` 1.2.2 and `commons-logging` 1.2 jars from Maven Central

To release a new version, change `version` in `build.gradle.kts` and `VERSION_NAME` in `BuildConfig.kt`.
Running the new installer updates the app in place and keeps settings. The PC app does not update itself.
