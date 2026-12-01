# Improvements to Make

## Launcher icon shows a generic Android logo

On the Fire TV (AFTTIFF43, Fire OS 7), the sideloaded app's tile shows the stock Android icon instead of `ic_launcher`. Sideloaded apps never get the rectangular banner; that only comes from Amazon for Appstore installs. The square icon should still show, though: OpenVPN's does.

Tried, without success:
- Moving the icon from `mipmap-*` to `drawable-*`
- A clean uninstall and reinstall, plus version bumps (0.2, 0.3)
- Rebooting the TV
- Installing with `-i com.android.packageinstaller` to match OpenVPN

Ideas to try next:
- Remove `android:banner` from the manifest in case it confuses the launcher
- Match OpenVPN's icon more closely: icon in `mipmap-*`, and a 96x96 PNG with transparency
- Compare OpenVPN's manifest with `aapt2 dump badging` for other differences
