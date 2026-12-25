<p align="center"><img src="docs/icon.svg" width="120" alt="Ondi, a smiling ondeh-ondeh"></p>

<h1 align="center">Ondi</h1>

<p align="center"><b>An expense tracker for Malaysia that has no internet permission.</b><br>
No account, no ads, no cloud. Your spending stays on your phone.<br>
English · Bahasa Melayu · 中文</p>

<p align="center">
<a href="https://github.com/Aug3nst3rn28/Ondi/releases/latest"><b>⬇ Download</b></a> ·
<a href="#build-it-yourself">Build it yourself</a> ·
<a href="CONTRIBUTING.md">Contribute</a>
</p>

<p align="center">
<a href="https://github.com/Aug3nst3rn28/Ondi/actions/workflows/android.yml"><img src="https://github.com/Aug3nst3rn28/Ondi/actions/workflows/android.yml/badge.svg" alt="Build"></a>
<img src="https://img.shields.io/badge/Android-9%2B-3DDC84" alt="Android 9 or newer">
<a href="LICENSE"><img src="https://img.shields.io/badge/licence-MIT-blue" alt="MIT licence"></a>
<a href="https://github.com/Aug3nst3rn28/Ondi/stargazers"><img src="https://img.shields.io/github/stars/Aug3nst3rn28/Ondi?style=social" alt="Stars"></a>
</p>

## What it does

- **Spots payments** from the alerts of Touch 'n Go eWallet, MAE, Samsung Wallet and more. Nothing counts until you tap Add.
- **Reads receipts**, including item discounts and 5 sen rounding.
- **Reminds you to pay bills** such as rent and Wi-Fi, then records them for you.
- **Tracks installments** month by month.
- **Tracks credit card cashback** and shows where to spend next.
- **Keeps it light:** no photos stored, three months of records, encrypted backup.

> **Early version.** Some banks' alerts have not been checked against real ones, and not every part has been
> tried on a phone. [Details](docs/DEVELOPMENT.md#status). Reports are very welcome.

## Install

Android 9 or newer. APK files are on the [Releases page](https://github.com/Aug3nst3rn28/Ondi/releases).

**On many phones in Malaysia, Google Play Protect blocks a downloaded Ondi APK.** It does this to any app
downloaded through a browser, chat app or file manager that can read notifications, which Ondi needs to spot
payments ([Google's explanation](https://developers.google.com/android/play-protect/warning-dev-guidance)).
Please don't switch Play Protect off. Build Ondi yourself and install it from your computer instead.

## Build it yourself

1. Download or clone this repository.
2. Open it in Android Studio 2026.2.2 or newer.
3. Connect your phone with USB debugging on, then press **Run**.

On Windows, `setup-windows.cmd` sets everything up. More in the [developer notes](docs/DEVELOPMENT.md).

## Help out

Good first contributions:

- Add the wording of **your bank's or wallet's** payment alert.
- Report a **receipt** that was read wrong.
- Add your **credit card's** cashback table.
- Improve the Malay or Chinese wording.

See [CONTRIBUTING.md](CONTRIBUTING.md).

**If Ondi helps you, please ⭐ star it.** It helps other Malaysians find it.

## Licence

[MIT](LICENSE). Fonts: Fredoka and Nunito, [SIL Open Font License](app/src/main/assets/font-licences.txt).
