package my.ondi.domain.model

import my.ondi.domain.money.Sen

enum class PaymentMethod { CASH, TNG_EWALLET, MAE, GRABPAY, SHOPEEPAY, DUITNOW_QR, BANK_TRANSFER, CREDIT_CARD, DEBIT_CARD, SAMSUNG_WALLET, OTHER }

enum class ExpenseSource(/** Added by Ondi on its payment date, so it doesn't show that the user recorded anything. */ val automatic: Boolean = false) {
    MANUAL, INSTALLMENT(automatic = true), NOTIFICATION, RECEIPT, BILL(automatic = true),
    /** Paying a credit card's bill. What was bought with the card is recorded already, so only [Expense.unrecordedSen] of it is spending. */
    CARD_BILL,
}

data class Category(
    val id: Long = 0,
    val name: String,
    /** Emoji, so there is no icon font to ship and any keyboard can pick one. */
    val icon: String,
    val colorArgb: Int,
    val archived: Boolean = false,
    val sortOrder: Int = 0,
)

data class Expense(
    val id: Long = 0,
    val amountSen: Sen,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    val occurredAt: Long,
    val merchant: String = "",
    val note: String = "",
    val tags: List<String> = emptyList(),
    val source: ExpenseSource = ExpenseSource.MANUAL,
    /** Shared by the expenses one receipt was split into. */
    val receiptId: Long? = null,
    /** The user's own card this was paid with, when it is one the app tracks. */
    val cardId: Long? = null,
    /** The part of a credit card bill that went on things that aren't recorded. Null when nobody has worked it out, which counts as none. */
    val unrecordedSen: Sen? = null,
) {
    val isCardBill: Boolean get() = source == ExpenseSource.CARD_BILL
    /** What this adds to every total. Use it instead of [amountSen] wherever spending is added up. */
    val spentSen: Sen get() = if (isCardBill) unrecordedSen ?: 0 else amountSen
}

val List<Expense>.spentSen: Sen get() = sumOf { it.spentSen }

data class ExpenseFilter(
    val fromMillis: Long? = null,
    /** Exclusive. */
    val toMillis: Long? = null,
    /** Leaves out credit card bills that don't count, because their category means nothing. */
    val categoryId: Long? = null,
    val paymentMethod: PaymentMethod? = null,
    val cardId: Long? = null,
    val query: String = "",
)

/**
 * These names are what the database stores and what CategoryGuess looks for. The app shows them in the user's language
 * (see builtInCategories in Words.kt) until the user gives a category a name of their own.
 */
object DefaultCategories {
    val all: List<Category> = listOf(
        "Groceries" to ("🛒" to 0xFF2FA866),
        "Dining" to ("🍽️" to 0xFFFF8A3D),
        "Mamak" to ("🍛" to 0xFFE2574C),
        "EV Charging" to ("🔌" to 0xFF2E9BE6),
        "Tolls" to ("🛣️" to 0xFF5F7A8A),
        "Parking" to ("🅿️" to 0xFF2A62C9),
        "Fuel" to ("⛽" to 0xFFA8683F),
        "Utilities" to ("💡" to 0xFFF2B01E),
        "Telco" to ("📶" to 0xFFC04BD0),
        "Housing" to ("🏠" to 0xFF5B7BF0),
        "Rent" to ("🔑" to 0xFFB0703A),
        "Family Support" to ("👨‍👩‍👧" to 0xFFF2557A),
        "Healthcare" to ("💊" to 0xFF16B5A6),
        "Shopping" to ("🛍️" to 0xFFA765E0),
        "Subscriptions" to ("📺" to 0xFF7A6BF2),
        "Installments" to ("📆" to 0xFF3D93B5),
        "Tax/Fees" to ("🧾" to 0xFF8FA32B),
        "Misc" to ("📦" to 0xFF8A94A3),
    ).mapIndexed { i, (name, look) ->
        Category(name = name, icon = look.first, colorArgb = look.second.toInt(), sortOrder = i)
    }

    const val INSTALLMENTS = "Installments"
    const val TAX = "Tax/Fees"
    const val MISC = "Misc"
}
