package my.ondi.domain.capture

import my.ondi.domain.model.PaymentMethod

data class KnownApp(
    val packageName: String,
    val label: String,
    val method: PaymentMethod,
    /** The bank whose cards and accounts it tells about, in the words [my.ondi.domain.card.CardMatch] uses. */
    val bank: String? = null,
    /** Payments come out of its own balance, so another app with a balance never tells about the same one. */
    val holdsMoney: Boolean = true,
    /** Who was paid when the alert doesn't say, for apps that sell things themselves. */
    val shop: String? = null,
)

/**
 * Ticked for the user when they turn detection on, if installed. The picker lists every app that is actually on the phone,
 * so one that isn't here, or was renamed, can still be ticked by hand.
 */
object KnownPaymentApps {
    const val SAMSUNG_WALLET = "com.samsung.android.spay"
    const val GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"

    val all = listOf(
        KnownApp("my.com.tngdigital.ewallet", "Touch 'n Go eWallet", PaymentMethod.TNG_EWALLET),
        KnownApp("com.maybank2u.life", "MAE", PaymentMethod.MAE, bank = "maybank"),
        KnownApp(SAMSUNG_WALLET, "Samsung Wallet", PaymentMethod.SAMSUNG_WALLET, holdsMoney = false),
        KnownApp(GOOGLE_WALLET, "Google Wallet", PaymentMethod.OTHER, holdsMoney = false),
        KnownApp("com.grabtaxi.passenger", "Grab", PaymentMethod.GRABPAY, holdsMoney = false, shop = "Grab"),
        KnownApp("com.shopee.my", "Shopee", PaymentMethod.SHOPEEPAY, holdsMoney = false, shop = "Shopee"),
        KnownApp("com.shopeepay.my", "ShopeePay", PaymentMethod.SHOPEEPAY),
        KnownApp("my.com.myboost", "Boost", PaymentMethod.OTHER),
        KnownApp("com.tpaay.bigpay", "BigPay", PaymentMethod.OTHER),
        KnownApp("my.com.hongleongconnect.mobileconnect", "HLB Connect", PaymentMethod.BANK_TRANSFER, bank = "hlb"),
        KnownApp("com.cimb.cimbocto", "CIMB OCTO", PaymentMethod.BANK_TRANSFER, bank = "cimb"),
        KnownApp("com.pbb.mypb", "MyPB", PaymentMethod.BANK_TRANSFER, bank = "pbb"),
        KnownApp("com.rhbgroup.rhbmobilebanking", "RHB Mobile Banking", PaymentMethod.BANK_TRANSFER, bank = "rhb"),
        KnownApp("com.ambank.ambankonline", "AmOnline", PaymentMethod.BANK_TRANSFER, bank = "ambank"),
        KnownApp("com.bsn.mybsn", "myBSN", PaymentMethod.BANK_TRANSFER, bank = "bsn"),
        KnownApp("my.com.hsbc.hsbcmalaysia", "HSBC Malaysia", PaymentMethod.BANK_TRANSFER, bank = "hsbc"),
        KnownApp("my.com.gxbank.app", "GXBank", PaymentMethod.BANK_TRANSFER, bank = "gxbank"),
        KnownApp("my.rytbank.app", "Ryt Bank", PaymentMethod.BANK_TRANSFER, bank = "ryt"),
    )
    private val byPackage = all.associateBy { it.packageName }
    private val HINT = Regex("bank|wallet|pay|duit|money|cimb|rhb|uob|ocbc|hsbc|bsn|affin|alliance|boost|setel", RegexOption.IGNORE_CASE)

    fun find(packageName: String): KnownApp? = byPackage[packageName]

    /** Likely enough to be put at the top of the picker. */
    fun looksFinancial(packageName: String, label: String) =
        find(packageName) != null || HINT.containsMatchIn(packageName) || HINT.containsMatchIn(label)
}
