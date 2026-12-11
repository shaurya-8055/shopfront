# Tablet setup (counter kiosk)

The display tablet runs Shopfront as a locked kiosk. This needs the app to be the **device owner**, which can only be set on a freshly reset tablet with no accounts.

## Steps

1. **Factory reset** the tablet.
2. In the setup wizard, **skip adding a Google account** (and any other account). `dpm set-device-owner` fails if any account exists on the device.
3. Enable **USB debugging** (Settings > About tablet > tap Build number 7 times, then Developer options > USB debugging).
4. From the laptop: `adb install shopfront.apk`
5. `adb shell dpm set-device-owner com.shaurya.shopfront/.kiosk.ShopfrontAdminReceiver`
6. Open the app, choose **Pair this tablet**, enter the pairing code. Kiosk mode turns on automatically for a paired display.

Check: Home, Back and Recents do nothing, the notification shade does not open, and the tablet reboots straight into the app.

## Hidden exit

Tap the top-left corner (about 1 cm square) **5 times within 3 seconds**, then enter the **6-digit PIN**. The settings screen has shop hours, Re-sync now, Check for update, Exit kiosk and Remove device owner.

## Undo device owner

Hidden exit > PIN > settings > **Remove device owner** (this exits kiosk, then calls `clearDeviceOwnerApp`). If the app is not usable, a factory reset also removes it. Note: `dpm remove-active-admin` only works for debuggable builds.

## Troubleshooting

- `Not allowed to set the device owner because there are already some accounts on the device`: remove all accounts, or factory reset and skip account setup.
- Without device owner the app falls back to screen pinning (the user can unpin with Back + Recents).
- On Android 12 / 12L, the wake-up alarm needs "Alarms & reminders" allowed for the app; otherwise it wakes within about 10 minutes of opening time.
