# Contributing

Thanks for helping. The most useful thing right now is **testing on real headsets**, especially Quest 3S and the settings the README lists as unconfirmed.

## Reporting a problem

Open an issue with your headset model, system version (Settings → About), Lumen version, the settings you used, and what happened.

A `logcat` helps, but read it before posting: it can contain app names and other personal details.

## Changing the code

1. Fork and create a branch.
2. Run `pwsh tools/test.ps1` and `./gradlew assembleFreeDebug`.
3. Say in the pull request whether you tried it on a headset.

Keep the app free of third-party dependencies, and keep shell text out of the web layer: the page sends names and values, and `Bridge.java` checks them.
