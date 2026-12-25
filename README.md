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
  *Full version only, see [Install](#install).*
- **Reads receipts**, including item discounts and 5 sen rounding.
- **Reminds you to pay bills** such as rent and Wi-Fi, then records them for you.
- **Tracks installments** month by month.
- **Tracks credit card cashback** and shows where to spend next.
- **Keeps it light:** no photos stored, three months of records, encrypted backup.

> **Early version.** Some banks' alerts have not been checked against real ones, and not every part has been
> tried on a phone. [Details](docs/DEVELOPMENT.md#status). Reports are very welcome.

## A look inside

<table>
<tr><td align="center"><img src="docs/screens/home.png" width="240" alt="Home screen with spending, budget and bills to pay"></td><td align="center"><img src="docs/screens/review.png" width="240" alt="Payments found from alerts, waiting to be added"></td><td align="center"><img src="docs/screens/bills.png" width="240" alt="Monthly bills and reminders"></td></tr>
<tr><td align="center"><b>Home</b><br>Spending, budget and bills due</td><td align="center"><b>Review</b> (full version)<br>Found payments, one tap to add</td><td align="center"><b>Monthly</b><br>Bills, with a Paid button</td></tr>
<tr><td align="center"><img src="docs/screens/cards.png" width="240" alt="Credit card cashback tracker"></td><td align="center"><img src="docs/screens/chinese.png" width="240" alt="Home screen in Chinese"></td><td></td></tr>
<tr><td align="center"><b>Cards</b><br>How far to the next cashback</td><td align="center"><b>中文</b><br>Also in Bahasa Melayu</td><td></td></tr>
</table>

<sub>Previews drawn from the app's screens with made-up data. They are not phone screenshots, so small details may differ.</sub>

## Designed to be easy

- **One tap to record.** A found payment comes with shop, amount and category filled in.
- **You stay in control.** Nothing found automatically counts until you add it.
- **A friendly nudge.** Ondi the ondeh-ondeh tells you how the month is going, and each recorded day earns a kuih.
- **Fits your phone.** Layouts adapt to small screens, tablets and large text.

## Install

Android 9 or newer.

| | Lite | Full |
|---|---|---|
| Get it | [Download the APK](https://github.com/Aug3nst3rn28/Ondi/releases/latest) | [Build it yourself](#build-it-yourself) |
| Receipts, bills, installments, cards, backup | ✓ | ✓ |
| Spots payments from alerts | – | ✓ |

**To install Lite:** open the downloaded file on your phone and allow installs from your browser when Android asks.

**Why two versions?** Spotting payments means reading notifications, and Google Play Protect blocks downloaded apps
that can do that ([Google's explanation](https://developers.google.com/android/play-protect/warning-dev-guidance)).
Lite can't read them. Please don't switch Play Protect off for the full version: install it from your computer.

Going from one version to the other? Make a backup in Settings first, because they may be signed with different keys.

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
