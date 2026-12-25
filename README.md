<p align="center"><img src="docs/icon.svg" width="120" alt="Ondi, a smiling ondeh-ondeh"></p>

<h1 align="center">Ondi</h1>

<p align="center"><b>Track every ringgit without handing your money data to anyone.</b><br>
A free expense tracker made for Malaysia. No account, no ads, no cloud, and no internet permission at all.<br>
English · Bahasa Melayu · 中文</p>

<p align="center">
<a href="https://github.com/Aug3nst3rn28/Ondi/releases/latest"><img src="https://img.shields.io/badge/Download_APK-Android_9%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Download the APK"></a>
&nbsp;
<a href="https://github.com/Aug3nst3rn28/Ondi"><img src="https://img.shields.io/badge/Star_on_GitHub-FFD43B?style=for-the-badge&logo=github&logoColor=black" alt="Star Ondi on GitHub"></a>
</p>

<p align="center">
<a href="https://github.com/Aug3nst3rn28/Ondi/releases/latest"><img src="https://img.shields.io/github/v/release/Aug3nst3rn28/Ondi?label=release" alt="Latest release"></a>
<a href="https://github.com/Aug3nst3rn28/Ondi/actions/workflows/android.yml"><img src="https://github.com/Aug3nst3rn28/Ondi/actions/workflows/android.yml/badge.svg" alt="Build"></a>
<img src="https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
<a href="LICENSE"><img src="https://img.shields.io/badge/licence-MIT-blue" alt="MIT licence"></a>
<a href="https://github.com/Aug3nst3rn28/Ondi/stargazers"><img src="https://img.shields.io/github/stars/Aug3nst3rn28/Ondi?style=social" alt="Stars"></a>
</p>

## Why Ondi?

Most expense apps want you to sign up, sync to their servers or link your bank. Ondi does none of that.

- 🔒 **Private by design.** Ondi can't go online. It doesn't even ask Android for internet access, and every Lite build is checked for that.
- 🇲🇾 **Made for how Malaysians pay.** eWallet and bank alerts, SST and 5 sen rounding on receipts, credit card cashback tiers.
- ⚡ **Less typing.** Ondi fills in the shop, amount and category from your payment alerts and receipts. You just tap **Add**.
- 🪶 **Light.** No photos stored and only the last three months of records, so it stays small and fast.
- 💸 **Free and open source.** MIT licence. Read the code, build it yourself, or just download it.

## A look inside

<table>
<tr><td align="center"><img src="docs/screens/home.png" width="240" alt="Home screen with spending, budget and bills to pay"></td><td align="center"><img src="docs/screens/review.png" width="240" alt="Payments found from alerts, waiting to be added"></td><td align="center"><img src="docs/screens/bills.png" width="240" alt="Monthly bills and reminders"></td></tr>
<tr><td align="center"><b>Home</b><br>Spending, budget and bills due</td><td align="center"><b>Review</b> (full version)<br>Found payments, one tap to add</td><td align="center"><b>Monthly</b><br>Bills, with a Paid button</td></tr>
<tr><td align="center"><img src="docs/screens/cards.png" width="240" alt="Credit card cashback tracker"></td><td align="center"><img src="docs/screens/chinese.png" width="240" alt="Home screen in Chinese"></td><td></td></tr>
<tr><td align="center"><b>Cards</b><br>How far to the next cashback</td><td align="center"><b>中文</b><br>Also in Bahasa Melayu</td><td></td></tr>
</table>

<sub>Previews drawn from the app's screens with made-up data. They are not phone screenshots, so small details may differ.</sub>

## New in 1.1

- Credit card bill payments no longer count your purchases twice, and monthly bills can pay a card.
- Restaurant receipts with quantity and unit price columns are read correctly.
- A second offline reader checks receipts that don't add up.

## What it does

| | |
|---|---|
| 🔔 **Spots payments** | Picks up alerts from apps like Touch 'n Go eWallet, MAE, Samsung Wallet, Grab, ShopeePay, Boost, BigPay, CIMB OCTO and other Malaysian banks. Nothing counts until you tap Add. *Full version only, see [Get Ondi](#get-ondi).* |
| 🧾 **Reads receipts** | Snap or pick a receipt. Item discounts, service charge, SST and 5 sen rounding are handled. If the items don't add up, a second reader on your phone tries again, and Ondi tells you if they still don't. It found the right total on 96.6% of a held-out set of real Malaysian receipts. The photo is never saved. |
| 📅 **Bills that record themselves** | Rent, Wi-Fi, phone: get a reminder, tap Paid, and it's recorded. |
| 🔁 **Installments** | Tracks each month of an installment plan for you. |
| 💳 **Credit card cashback** | Shows how far you are from each cashback tier and where to spend next. Never asks for your card number. |
| 🏦 **Card bills without double counting** | Paying your credit card bill doesn't count your purchases twice. Only the part you never recorded is added as spending. |
| 🔐 **Backup and export** | Encrypted backup and restore, plus CSV or JSON export. |
| 🍡 **A little fun** | Ondi the ondeh-ondeh tells you how the month is going, and each recorded day earns a kuih. |

Layouts adapt to small screens, tablets and large text.

## Get Ondi

**Android 9 or newer.** About 42 MB, no sign-up.

1. **[Download the latest APK](https://github.com/Aug3nst3rn28/Ondi/releases/latest)** on your phone.
2. Open the file and allow installs from your browser when Android asks.
3. Open Ondi and record your first expense.

| | Lite | Full |
|---|---|---|
| Get it | [Download the APK](https://github.com/Aug3nst3rn28/Ondi/releases/latest) | [Build it yourself](#build-it-yourself) |
| Receipts, bills, installments, cards, backup | ✓ | ✓ |
| Spots payments from alerts | – | ✓ |

**Why two versions?** Spotting payments means reading notifications, and Google Play Protect blocks downloaded apps
that can do that ([Google's explanation](https://developers.google.com/android/play-protect/warning-dev-guidance)).
Lite can't read them. Please don't switch Play Protect off for the full version: install it from your computer.

**Updating Lite?** Install the new APK over the old one and your records stay. Make a backup in Settings first, to be safe.

Going from one version to the other? Make a backup in Settings first, because they may be signed with different keys.

> **Early version.** Some banks' alerts have not been checked against real ones, and not every part has been
> tried on a phone. [Details](docs/DEVELOPMENT.md#status). Found something off?
> [Open an issue](https://github.com/Aug3nst3rn28/Ondi/issues/new/choose). Every report makes Ondi better for everyone.

## Build it yourself

1. Download or clone this repository.
2. Open it in Android Studio 2026.2.2 or newer.
3. Connect your phone with USB debugging on, then press **Run**.

On Windows, `setup-windows.cmd` sets everything up. More in the [developer notes](docs/DEVELOPMENT.md).

## Help make Ondi better

You don't need to write code to help. Good first contributions:

- Add the wording of **your bank's or wallet's** payment alert.
- Report a **receipt** that was read wrong.
- Add your **credit card's** cashback table.
- Improve the **Malay or Chinese** wording.

See [CONTRIBUTING.md](CONTRIBUTING.md) to get started.

## ⭐ Like Ondi?

A star costs nothing and helps other Malaysians find a private, free way to track their money.

<p align="center">
<a href="https://github.com/Aug3nst3rn28/Ondi"><img src="https://img.shields.io/badge/Star_Ondi-FFD43B?style=for-the-badge&logo=github&logoColor=black" alt="Star Ondi on GitHub"></a>
</p>

Sharing it with a friend helps just as much. Terima kasih! 谢谢!

## Licence

[MIT](LICENSE). Fonts: Fredoka and Nunito, [SIL Open Font License](app/src/main/assets/font-licences.txt).
Second receipt reader: PaddleOCR and ONNX Runtime, [Apache 2.0 and MIT](app/src/main/assets/receipt/licences.txt).
