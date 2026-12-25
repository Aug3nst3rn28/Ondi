# Ondi: developer notes

Offline expense tracker for Malaysia, in English, Bahasa Melayu and Chinese. It spots payments from the alerts
your wallets and banks show, reads receipts, reminds you to pay your monthly bills, adds them and your installments by itself, and works out what each credit card pays back. Kotlin, Jetpack Compose, Room. Android 9+ (minSdk 28), targets Android 17 (SDK 37).

The app was first called KiraDuit. Backups made under that name still restore.

## Status

| Part | Checked how |
|---|---|
| Money, monthly bills, installments, credit cards, tax, parsers, analytics, export, encryption, kuih tray | 173 unit tests, all passing (the 2 that need the SROIE set are skipped without it) |
| Receipt reading | 624 real Malaysian receipts, see below. The second text reader on photos of 157 of them, **not on a phone yet** |
| Payment detection | The sentences real apps send, see below. The way from an alert to a saved expense, run on a PC |
| Database, 3-month clean-up, backup and restore, upgrading an old KiraDuit backup | Room's own code run against SQLite on a PC, for Android 9 and 16 |
| What each screen does with the data | Run on a PC against the same database |
| Bill reminders | From the alarm to the notification and its buttons, after a restart and an update, run on a PC for Android 9 and 16 |
| Translations | `TranslationsTest`: every string in all three languages, with the same placeholders |
| Compose, Room and Hilt code | Compiled with the exact library versions in `libs.versions.toml` |
| Shrunk release code | Run through the R8 that comes with this Android Gradle Plugin |
| App build, receipt scanning, the kuih screens, languages, setting up payment detection | Built in Android Studio and run on a Huawei phone |
| Monthly bills and their reminders, payment detection with real payments, the release version | **Not run on a phone yet** |

## Build

**Windows:** double-click `setup-windows.cmd`. It installs Android Studio if needed, builds, tests, and saves the
output to `build-logs/latest.txt`. Run it again whenever you want a clean check.

By hand:

1. Open the folder in Android Studio 2026.2.2 or newer and let it sync. It downloads SDK 37.1 and Gradle 9.9.3.
2. Run `app` on the phone, or `./gradlew :app:assembleDebug`.
3. Tests: `./gradlew :domain:test :app:testDebugUnitTest :data:testDebugUnitTest`

**The small version.** A debug build is much bigger, because nothing unused is taken out. For daily use choose
Build > Select Build Variant > `app: release`, then Run. That one is about 42 MB, some 26 MB of it the second text reader, and scrolls more smoothly. Both have the same id
and key, so switching between them keeps your records. It is signed with your computer's debug key: use a key of your own before
publishing.

No Android Studio? Push to GitHub: `.github/workflows/android.yml` builds the APK and attaches it to the run.
Debug builds also have **Settings > Load sample data**.

## Structure

```
domain/   Plain Kotlin, no Android. Rules, use cases, repository interfaces, most tests.
  money/ bill/ installment/ card/ capture/ receipt/ habit/ analytics/ export/ backup/ repository/ usecase/
data/     Room (db/), repositories (repo/), settings, encrypted backup, Housekeeping, DailyWorker, Hilt wiring
app/      Compose screens (ui/), payment detection (capture/), bill reminders (reminder/), the two text readers (receipt/)
```

UI > ViewModel > use case or repository interface > Room. `domain` depends on nothing else here.
Exact dependency versions: `gradle/libs.versions.toml`. Schema: `schema.sql` (in this folder).

## Languages

Settings > Language. "Same as phone" follows the phone and falls back to English.

- All text is in `app/src/main/res/values`, `values-ms` and `values-zh`. Every key has to be in all three; `TranslationsTest` checks.
- To add a language: translate a copy of `strings.xml`, including the date patterns and `locale_tag` at the top. Then add it to
  `AppLanguage`, `locales_config.xml`, `localeFilters` in `app/build.gradle.kts`, and `TranslationsTest`.
- Built-in categories and card lines keep their English names in the database and are translated when shown
  (`ui/common/Words.kt`), so changing language never touches records.
- `domain` hands out facts such as `CardTip.Unlock`, never sentences.
- Android answers in the phone's language when asked for another app's name. `CaptureAccess.nameOf` asks in Ondi's language instead.
- Steps that lead through the phone's own menus name them in both languages when the two differ, such as "App launch (应用启动管理)".
  Those names are the `menu_` strings.

## Credit cards

Add a card and its tracker starts by itself: where the month stands, what is left on every line, and how much to spend where.

- `CreditCard` is the bank's cashback table. `CardTracker` works out the month, `CardGoals` the targets, `CardAdvice` what Ondi says.
- **Two targets.** "Best return" stops where another ringgit would earn little. "Every limit" is the least spending that earns
  everything the card can pay. For HLB Wise that is RM55.67 back for RM1,000, or RM65 back for RM1,933.34.
- **A shop decides before a category does.** Foodpanda is online spending to the bank, not dining.
- **eWallet reloads** count for the card but aren't expenses until the wallet is spent, so they are recorded on the card's page.
- Installment payments never count, because banks leave them out.
- **Everything is an estimate.** Banks go by the day a payment is posted and by the shop's own merchant code. The app sees neither.
- The app never asks for a card number.

`CardPreset` holds the ready-made cards. HLB Wise follows
[Hong Leong's terms](https://www.hlb.com.my/content/dam/hlb/my/images/News_Updates/2026/revision-of-tnc-for-hlb-credit-cards/hlb-wise-credit-card-tnc-en.pdf)
as updated on 5 August 2026. To add another: copy the bank's table into `CardPreset`, and its notes into the three `strings.xml`
files and `NotesCard`. When a bank changes its terms, change the preset and its date. Cards already added keep the old numbers
until they are edited.

## What is kept, and for how long

- **Three months.** `Housekeeping` deletes anything older once a day. The number is in `Retention.kt`.
- The first run only notes the date, and so does the first run after the phone's clock jumps ahead or a backup is restored.
  Deleting can't be undone, so it waits a day.
- A running installment plan remembers which months are paid, however long ago. A finished plan goes with its last payment.
- A monthly bill only remembers which month comes next.
- Streaks and full trays survive: what they need is written down before the records go.
- **No photos.** A receipt photo is read in memory and dropped. The items on it aren't kept either, only one expense per category.
- The database has no write-ahead log and gives space back after deleting. Empty, it is about 140 KB.
- **Settings > Delete all data** removes everything except the theme and language.

## Screen sizes

`ui/common/Adaptive.kt` lays every screen out from the size of the window, not the kind of device, so turning the phone, unfolding
it or splitting the screen takes effect on the spot without losing what was typed.

| Window | What changes |
|---|---|
| Under 600 dp wide | Tabs at the bottom, cards in one column |
| 600 dp and wider | Tabs at the side, cards in two or three columns |
| Under 480 dp high | The main button moves into the top bar; dates and times are typed instead of picked |
| Large system text | Tiles go down a column, amounts move under their names, nothing is cut off |

## Look and feel

The theme is a kuih stall. Colours, fonts and shapes are in `ui/theme/Theme.kt`, shared pieces in `ui/common/Playful.kt`.

- **Ondi**, an ondeh-ondeh, says where the month stands. What Ondi has to say is decided in `domain/habit/Cheers.kt`, so it can be tested.
- **The kuih tray** gives one kuih for each day recorded. A day without spending earns the same kuih, and a missed day can be
  filled in later: the reward is for keeping records, never for spending. Automatic installments don't count.
- **Categories** cover one thing each. "Add new" sits at the end of every category picker, and the new one is chosen straight away.
- **Installments** are drawn as kuih lapis, one layer per month. **Monthly bills** get a calendar page with their payment date on it.
- Colours never carry meaning alone, and movement stops when Android's animations are turned off.
- Fonts: Fredoka and Nunito, SIL Open Font License, licence text in `app/src/main/assets/font-licences.txt`. They are cut down to
  the Latin characters the app uses; Chinese uses the phone's own font.

## Rules worth knowing

**Money** is an integer number of sen. Splits use largest remainder, so parts always equal the total.

**Months and days** always use Malaysian time.

**Monthly bills**
- Rent, Wi-Fi and the like: a name, an amount and a payment date, kept on the Monthly tab until deleted. They have no end;
  what ends after a number of months is an installment.
- `BillManager.reconcile()` adds what has come due. The daily worker (00:20) and every app open both call it.
- No duplicates: a bill's `nextMonth` only moves forward, in the same transaction that adds the expense, and the expense has a
  unique key. Deleting the expense doesn't bring it back.
- The 31st falls on the last day of shorter months.
- **Not counted twice.** If an expense for the same amount is there within 7 days of the payment date, with a similar name or
  the same category, the bill moves on without adding another. The Monthly tab says so and offers to add it anyway.
- The other way round, an alert or a typed entry for the same amount within 7 days of a bill or installment that Ondi added is
  flagged as already recorded.
- Pausing leaves out the payments that come up meanwhile.
- A bill paid with a card counts for its cashback, unlike an installment.

**Reminders to pay**
- Each bill has its own: never, on the payment date, or 1, 3 or 7 days ahead and once more on the date. One time of day, 9:00 AM
  to begin with, goes for all of them. Bills from before version 8 of the database get one the day before.
- `BillManager.reminders()` says what is due, what to show and when to look again. `BillReminders` shows it and has Android wake
  the app for the next one. `OndiApp` keeps it up with every change for as long as the process runs, so a restart, the daily
  worker or an edit all plan it again.
- Each is shown once. One that was missed comes late, up to 3 days after the date, and only if Ondi doesn't know of a payment.
- **Paid** only ends the reminders for that month. The expense is still added on the payment date. An expense the user has
  recorded for the bill (see "Not counted twice") ends them as well.
- "Bills to pay" on Home and the Monthly tab shows the same, for phones that hold notifications back.
- On Android 12 and later a reminder can be up to an hour late: only clock apps may ask for the exact minute there.

**Credit card bills**
- Paying the bill isn't spending: what was bought with the card is recorded already. The payment is saved as
  `ExpenseSource.CARD_BILL`, which shows in the list and in exports but is left out of every total, budget and cashback.
- "This pays a credit card bill" on the expense form sets it, also on an expense that was saved before.
- `CheckCardBill` asks about a new expense that is named like a card bill or after one of the user's cards, or whose amount is
  exactly what went on a card in one of the last two months that are over. Fees and interest are spending.
- What was paid beyond the recorded purchases counts as spending (`Expense.unrecordedSen`): paying 220 when 120 is recorded counts 100.
  `CardBill.check` compares with the card's last month that is over, less what earlier payments of the same bill covered. The card is the
  one the payment is named after, the only one there is, or the one picked on the form. The form shows the amount and it can be changed.
- It is worked out when the payment is saved, not on every look: purchases older than three months are deleted, which would make it grow.
  A purchase added to that month later doesn't change it. When nothing at all is recorded for the card, nothing counts until the user says so.
- Add up `spentSen`, never `amountSen`.
- A monthly bill can be one too (`MonthlyBill.cardBill`): it reminds and records as usual, without counting. The switch on its form
  follows the name until it is touched. Bills from before that are asked about on the Monthly tab, and the answer goes for the
  payments they have added already.
- Such a bill moves on without adding a payment when one was recorded by hand within 7 days, for the same amount or named after the
  same card, because what a card bill comes to is different every month.
- In exports `amount_myr` and `amountSen` only have the part of these payments that counts, so they add up to what was spent. What was paid is in
  `card_bill_myr` and `cardBillSen`.

**Installments**
- `InstallmentManager.reconcile()` is the only posting path. The daily worker and every app open both call it.
- No duplicates, by three layers: a lock, a primary key on (plan, month), and a unique key on the expense.
- Billing day 31 falls on the last day of shorter months, without drifting.
- Pausing records anything already due. Resuming moves the missed months to the end.
- The last payment absorbs leftover sen. Edits spread the new balance over the remaining months.
- Deleting an installment's expense does not make it post again.

**Receipt tax**
- The printed amounts are used, not a calculated rate, because outlets differ on whether SST covers the service charge.
- A discount printed under an item belongs to that item, and the discounted price is what gets saved.
- Unticked items take their share of any bill discount, service charge and tax with them.
- 5 sen rounding applies only when the whole bill is kept.
- If the lines don't match the printed total, the screen says by how much.

**Receipt accuracy.** `MalaysianReceiptParser` weighs evidence instead of matching known shops: it works out the amount
paid from labels, cash less change, card slips and rounding, then finds the reading of the items that adds up to it.
On the public SROIE set of scanned Malaysian receipts, using that set's own text rather than the phone's OCR:

| | Receipts used while tuning (416) | Receipts kept aside (208) |
|---|---|---|
| Right total | 98.3% | 96.6% |
| Items add up to the right total | 96.4% | 91.8% |

**Two text readers.** ML Kit reads every photo. Only when its items don't add up to the printed total does `SecondReader` read the same
photo with PaddleOCR (PP-OCRv6 small, run by ONNX Runtime). `ReceiptReader` takes the second reading if that one adds up or is clearly
better. If neither adds up, the review screen warns as before. If a phone can't run it, the first reading is used.

- `TextReader` in `domain` does everything around the two models, so the tests and the phone run the same code.
- From the photos of every fourth SROIE receipt (157), it alone gave items adding up to the right total on 92%, and a wrong total
  that adds up on 1.
- ML Kit doesn't run on a PC, so the pair was measured with the older PP-OCRv4 in its place: 131 of 157 right by itself, 147 with the
  second reader, and 2 wrong totals that add up either way.
- Keep `onnxruntime` at a version without `INTERNET`. From 1.30 on it asks for it and sends usage data.
- The models are in `app/src/main/assets/receipt`, with their licences.

A phone's OCR adds its own mistakes, so expect lower on creased or faded paper. When things don't add up the app says so
and won't save without asking. The set dates from before SST; `ReceiptLayoutsTest` covers SST and newer layouts.
To re-measure after a change, see `ReceiptBenchmarkTest`.

**Migrations.** The schema is at version 11; `OndiDatabase.kt` holds the migrations and how to add one. There is no
destructive fallback. Commit the `data/schemas/` files that the build generates.

**Backup** is an encrypted zip (AES-256-GCM, PBKDF2 with 600,000 rounds) of the database. Backups made while the app was called
KiraDuit restore too; photos in them are skipped. Settings aren't included, so after a restore payment detection must be turned
on again and reminders come at 9:00 AM. CSV and JSON exports are not encrypted. The live database relies on Android's own storage encryption.

## Permissions

| Permission | Why |
|---|---|
| `CAMERA` | Receipt photos, asked for on use. The gallery picker needs none. |
| `POST_NOTIFICATIONS` | Ondi's own notifications: each payment it finds, and reminders to pay a bill. Asked for when detection is turned on or a bill with a reminder is saved. |
| `RECEIVE_BOOT_COMPLETED` | Android forgets when to wake Ondi for the next reminder once the phone is restarted. |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | On the service, so only Android can bind to it. The user grants access in system settings. |
| `INTERNET` | **Removed.** ML Kit's library requests it for usage metrics; the manifest strips it and the uploader. ONNX Runtime is kept at a version that doesn't ask. |
| Added by libraries | WorkManager: network state, wake lock, foreground service. |

`<queries>` lists launcher apps for the picker, avoiding the restricted `QUERY_ALL_PACKAGES`.

## Payment detection

Turn it on from the card on the home screen, or in Settings > Auto-detect payments. When one of the ticked apps alerts about a
payment, Ondi shows its own notification with the shop, amount, category and card filled in: Add, Change or Dismiss. Nothing
counts until it is added, and whatever isn't answered waits under "Payments to review". It pops up without a sound. Huawei and some
others leave banners off for apps they don't know, so the test on the setup screen stays up for 15 seconds and says where to turn them on.

1. `PaymentNotificationListener` gets the alert from Android. Alerts from apps that aren't ticked are dropped unread.
2. `HeuristicNotificationParser` finds the amount, shop, reference and way to pay, or decides it isn't a payment
   (`IgnoreReason`). The wording it goes by is in `AlertWords.kt`.
3. `CardMatch` finds the user's own card when the alert names it, so the cashback tracker counts the payment.
4. `SamePurchase` joins alerts about one purchase: Samsung Wallet's and the bank's, or the two MAE sends for online banking by card.
5. `PaymentAlerts` asks the user.

| Alerts from | The wording comes from |
|---|---|
| Touch 'n Go eWallet, MAE, Samsung Wallet, Google Wallet, myBSN, HSBC | Real alerts quoted in public projects |
| HLB Connect | A real alert for money received. Payments are read by common wording |
| CIMB, Public Bank, RHB, AmBank, GXBank, Ryt Bank, Grab, Shopee, Boost, BigPay | Common wording. **Not checked against real alerts** |
| Bank SMS, through the phone's SMS app | Samples quoted on forums, some of them old. Off unless ticked, and only SMS starting with RM0 are read |

**When one is missed or misread:** copy the alert's text, change the names and numbers, add it to `NotificationParserTest`, then
add the word it needs to `AlertWords`.

Skipped on purpose:

- Reloads, credit card bills, withdrawals and transfers to one's own account. That money counts when it is spent. An eWallet
  reload paid by credit card still has to be recorded on the card's page.
- Requests to approve a payment, failed payments, money received, reminders, adverts, and amounts in foreign currency only.

Limits:

- Wallets and banks have no public API for reading transactions. A payment without an alert can't be found. ShopeePay is
  [reported](https://github.com/EeZhe07/MyBudgetApp/pull/14) to show none after paying a shop's QR.
- Petrol paid by card at the pump may alert with the amount held instead of the final one. Use Change.
- Since Android 15, alerts the system treats as sensitive reach other apps with the text hidden.
- Some phones stop background apps. The setup screen has steps for Samsung, Huawei and others, and a test that shows whether
  alerts really arrive.
- Android blocks notification access for apps installed outside a store until you choose
  App info > menu > Allow restricted settings. The setup screen explains this.
- Google Play Protect can block an APK that has notification access if it was downloaded through a browser, chat app or file
  manager, in some countries. Installing over USB from Android Studio avoids that route.

Alert wording from [pinged](https://github.com/busyxiang/pinged), [MoneyDing](https://github.com/stig4534/MoneyDing),
[MyBudgetApp](https://github.com/EeZhe07/MyBudgetApp), [money2time](https://github.com/NelsonGan/money2time) and
[koban](https://github.com/Skooyo/koban). Only the sentences were used, never their code, and the shops, names and amounts in the
tests are made up.

## Google Play notes

Check the current policy pages before submitting; these change.

- **Prominent disclosure and consent:** shown in-app before access is requested, separate from the privacy policy. Done in `CaptureSetup.kt`.
- **Privacy policy:** required. Name the data read (amount, merchant, reference), and say it stays on the device.
- **Data safety form:** data that never leaves the device isn't "collected" under Play's definition. Confirm that when you submit.
- **Financial features declaration:** required for every app.
- **Core purpose:** be ready to explain why capture needs notification access. The app works fully without it.

Sources: [Play Protect guidance](https://developers.google.com/android/play-protect/warning-dev-guidance),
[disclosure best practices](https://support.google.com/googleplay/android-developer/answer/11150561),
[policy deadlines](https://support.google.com/googleplay/android-developer/answer/16550159)

## Adding a cloud receipt parser

Implement `ReceiptScanner`, change the binding in `ReceiptScanner.kt`, and restore `INTERNET` in the manifest.

## Not included

Traditional Chinese, receipts printed only in Chinese (the first text reader is the Latin one, and the parser looks for English and Malay words), points and miles cards, app lock,
home screen widget, income tracking, multiple currencies.

## Publishing a release

What gets published is the `lite` build type: the small version without payment detection. `app/src/lite/AndroidManifest.xml`
takes the notification listener out, and `BuildConfig.CAPTURE` hides the screens that lead to it. Google Play Protect blocks
downloaded apps that declare a listener.

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Android Studio: Build > Generate Signed App Bundle or APK > APK, choose your own key, variant `lite`.
   The APK lands in `app/lite/`. Keep the key file and its password safe and out of Git: without them you can't update the app
   for anyone. Never publish one signed with the debug key.
3. Try that APK on a phone. It won't install over a copy run from Android Studio, because the key differs. Make a backup in
   Ondi's settings and uninstall first, or use another phone.
4. On GitHub: Releases > Draft a new release, tag it with the version (`v1.1.0`), attach the APK as `Ondi-1.1.0-lite.apk`, publish.
