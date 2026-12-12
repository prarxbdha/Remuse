# Remuse

Turns an old Android phone into a now-playing screen: the album cover, a blurred backdrop made
from it, the title and the artist. It follows whatever music app is playing on that phone.

Needs Android 6.0 or newer. It has no internet permission.

## Install

Build the app, then copy `app/build/outputs/apk/release/app-release.apk` to the phone and open it,
or run `adb install -r app/build/outputs/apk/release/app-release.apk`.

    .\gradlew assembleRelease

On first launch, turn on notification access. Android requires it before an app can see what
another app is playing. On Android 13 and newer the switch may be greyed out for an app installed
from a file: open App info, tap the three dots, and choose Allow restricted settings.

## Gestures

| Gesture            | Does                                |
| ------------------ | ----------------------------------- |
| Swipe left / right | Next / previous song                |
| Swipe up / down    | Volume                              |
| Double tap         | Play or pause                       |
| Hold               | Menu with shuffle, repeat, settings |

Shuffle and repeat use Android's standard media commands. If a player does not support those,
Remuse uses the player's own shuffle and repeat buttons, with that player's icons and labels. If it
has neither, the menu says so.

## Code

| File                      | Contents                                                  |
| ------------------------- | --------------------------------------------------------- |
| `NowPlayingRepository.kt` | Picks the active player, tracks its song, sends commands  |
| `MediaListenerService.kt` | Notification listener, needed for access to players       |
| `Artwork.kt`              | Finds the cover and blurs it in software                  |
| `NowPlayingScreen.kt`     | Main screen and gestures                                  |
| `Menu.kt`                 | Hold menu                                                 |
| `OtherScreens.kt`         | Onboarding and settings                                   |
| `FakePlayerReceiver.kt`   | Pretend player for emulators, in debug builds only        |

The release build is signed with this computer's debug key, which is fine for your own phones. Use
a real signing key before giving the app to anyone else.

## If Gradle fails on Windows

"Unable to establish loopback connection" means Java cannot open a socket in the temp folder. Run
this first in the same PowerShell window:

    $env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=C:/Users/Public"

Gradle needs Java 17 or newer. The one bundled with Android Studio works:

    $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
