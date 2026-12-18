# Runs the logic tests on this computer. Needs Node.js and a JDK; no headset.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$out = Join-Path ([IO.Path]::GetTempPath()) 'lumen-tests'
New-Item -ItemType Directory -Force $out | Out-Null

node --test "$root/tests/core.test.js"
if ($LASTEXITCODE -ne 0) { throw 'Settings tests failed' }

javac -d $out "$root/app/src/main/java/com/lumen/capture/studio/Motion.java" "$root/tests/MotionTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Could not compile the motion test' }
java -cp $out MotionTest
if ($LASTEXITCODE -ne 0) { throw 'Motion tests failed' }

$studio = "$root/app/src/main/java/com/lumen/capture/studio"
javac -encoding utf-8 -d $out "$studio/Gif.java" "$studio/ShotStatus.java" "$root/tests/StudioTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Could not compile the studio test' }
java -cp $out StudioTest
if ($LASTEXITCODE -ne 0) { throw 'Studio tests failed' }
