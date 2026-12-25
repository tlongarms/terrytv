#!/usr/bin/env bash
# Makes pc/build/TerryTV-Setup.exe, the Windows installer. Runs on Linux.
#
#   pc/tools/package-windows.sh PARTS
#
# PARTS is a folder holding what goes in besides our own code (see pc/README.md):
#   jdk-*.zip            Windows x64 JDK 21, for the Java that ships inside the app
#   mpv.7z               mpv-dev-x86_64 build, for libmpv-2.dll
#   launch4j-3.50.jar, launch4j-3.50-core.jar, launch4j-3.50-workdir-linux64.jar
# Needs: JDK 21, gradle, 7z, unzip, makensis (nsis), convert (imagemagick).
set -euo pipefail
parts=$(realpath "$1")
pc=$(realpath "$(dirname "$0")/..")
version=$(sed -n 's/^version = "\(.*\)"/\1/p' "$pc/build.gradle.kts")
out=$pc/build/windows
work=$pc/build/package
rm -rf "$out" "$work"
mkdir -p "$out" "$work"

(cd "$pc" && gradle -q windowsJars)

echo "Java"
unzip -q "$parts"/jdk-*.zip '*/jmods/*' -d "$work/jdk"
jlink --module-path "$work"/jdk/*/jmods \
  --add-modules java.desktop,java.logging,java.management,java.naming,java.prefs,java.sql,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.zipfs \
  --include-locales en-GB --strip-java-debug-attributes --no-header-files --no-man-pages --compress zip-6 --output "$out/jre"

echo "Video player"
7z e -y -bso0 -o"$out" "$parts/mpv.7z" libmpv-2.dll

echo "TerryTV.exe"
convert "$pc/src/main/resources/icon.png" -define icon:auto-resize=192,128,64,48,32,16 "$work/TerryTV.ico"
mkdir "$work/launch4j"
unzip -q "$parts/launch4j-3.50-core.jar" -d "$work/launch4j"
unzip -q "$parts/launch4j-3.50-workdir-linux64.jar" -d "$work"
cp -r "$work"/launch4j-3.50-workdir-linux64/* "$work/launch4j"
chmod +x "$work"/launch4j/bin/*
# launch4j finds its bin, head and w32api folders beside its own jar.
cp "$parts/launch4j-3.50.jar" "$work/launch4j/launch4j.jar"
cat > "$work/launch4j.xml" <<XML
<launch4jConfig>
  <dontWrapJar>true</dontWrapJar>
  <headerType>gui</headerType>
  <outfile>$out/TerryTV.exe</outfile>
  <errTitle>TerryTV</errTitle>
  <chdir>.</chdir>
  <icon>$work/TerryTV.ico</icon>
  <classPath><mainClass>uk.terry.terrytv.pc.MainKt</mainClass><cp>app/*.jar</cp></classPath>
  <singleInstance><mutexName>TerryTV</mutexName><windowTitle>TerryTV</windowTitle></singleInstance>
  <jre>
    <path>jre</path>
    <minVersion>21</minVersion>
    <maxHeapSize>1024</maxHeapSize>
    <opt>-Djna.library.path="%EXEDIR%"</opt>
    <opt>-Dfile.encoding=UTF-8</opt>
  </jre>
  <versionInfo>
    <fileVersion>$version.0</fileVersion><txtFileVersion>$version</txtFileVersion><fileDescription>TerryTV</fileDescription>
    <copyright>Terry</copyright><productVersion>$version.0</productVersion><txtProductVersion>$version</txtProductVersion>
    <productName>TerryTV</productName><internalName>TerryTV</internalName><originalFilename>TerryTV.exe</originalFilename>
  </versionInfo>
</launch4jConfig>
XML
java -Djava.awt.headless=true -cp "$work/launch4j/launch4j.jar:$work/launch4j/lib/*:$parts/lib/*" net.sf.launch4j.Main "$work/launch4j.xml"

cp "$pc/../FONT-LICENSE-IBM-Plex.txt" "$out/"
echo "Installer"
makensis -V2 -DVERSION="$version" -DSRC="$out" -DICON="$work/TerryTV.ico" -DOUT="$pc/build/TerryTV-Setup.exe" "$pc/tools/installer.nsi"
ls -lh "$pc/build/TerryTV-Setup.exe"
