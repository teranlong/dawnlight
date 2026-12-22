# Try it tonight (about 15 minutes)

## 1. Phone app, then connect the watch

**Phone:** no debugging needed. Download `dawnlight-phone.apk` from this repo's latest release and open it (or add the repo to [Obtainium](https://github.com/ImranR98/Obtainium) to get updates).

**Watch** (same Wi-Fi as the PC): Settings > System > About > Versions > tap Build number 7 times. Then Developer options > ADB debugging on, Wireless debugging on > Pair new device. In PowerShell, using the numbers on the watch:

    adb pair IP:PAIRING_PORT
    adb connect IP:PORT

`PORT` is on the main Wireless debugging screen and differs from the pairing port.

## 2. Install the watch app

This downloads the latest release. The script will warn that no phone was found; that is expected.

    powershell -ExecutionPolicy Bypass -File .\install.ps1

Add `-Local` to install a build from this PC instead.

## 3. Set up

1. **Watch:** open Dawnlight and allow everything it asks for, including heart rate in the background.
2. **Phone:** open Dawnlight, allow notifications. Wait for "On your watch ✓".

## 4. Test before sleeping (do not skip)

| Test | Expected |
|---|---|
| Tap "Test: ring the watch in about 3 minutes", dismiss on the watch | Watch vibrates; phone stays quiet |
| Same, with Bedtime Mode on | Watch still vibrates |
| Same, do not dismiss | Phone rings 10 minutes after the set time |
| Same, watch in airplane mode after "On your watch ✓" | Watch rings; phone rings 10 minutes later |

## 5. First night

- Add your wake time. It gets the 30-minute smart window automatically.
- **Also set a Google Clock alarm 15 minutes later.** This build has never run on real hardware.
- Wear the watch with enough charge. Off the wrist means no smart wake, only the set time.

## Known gaps

- If the watch reboots overnight and stays locked, its alarm is not re-armed until unlock. The phone backup still rings.
- Watch alarms are read-only once the phone manages them. Uninstall the watch app to undo.
- Debug build: fine for trying, not for Play.
