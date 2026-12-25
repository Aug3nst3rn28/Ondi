package my.ondi.domain.card

import java.time.LocalDate

/**
 * Cards whose details are filled in for the user, from the bank's own published terms. To add one: copy its table here, and
 * write its notes in the three strings.xml files (see NotesCard in CardsScreen.kt).
 */
enum class CardPreset(val card: String, val bank: String, /** When the bank last updated the terms these come from. */ val termsOf: LocalDate) {
    /** "Hong Leong Bank WISE Credit Card Terms and Conditions" on hlb.com.my. */
    HLB_WISE("HLB Wise", "Hong Leong Bank", LocalDate.of(2026, 8, 5)) {
        override fun create(idFor: (String) -> Long?) = CreditCard(
            name = card, colorArgb = 0xFF2B3A8F.toInt(), minSpendSen = 1000_00, otherBps = 20, lowBps = 20, lowCapSen = 2_00, yearlyFeeSen = 98_00, preset = this,
            rules = listOf(
                CashbackRule("Dining", 50, 1500, 20_00, setOfNotNull(idFor("Dining"), idFor("Mamak"))),
                CashbackRule(
                    "Groceries & Essentials", 50, 1000, 15_00, setOfNotNull(idFor("Groceries")),
                    // Pharmacies, and the only two convenience stores the terms name. Clinics don't count, so Healthcare isn't here.
                    listOf("Guardian", "Watsons", "Caring", "Alpro", "BIG Pharmacy", "Farmasi", "Pharmacy", "7-Eleven", "7Eleven", "MyNews"),
                ),
                CashbackRule("Petrol", 50, 1000, 15_00, setOfNotNull(idFor("Fuel"))),
                CashbackRule(
                    "Online spend", 100, 100, 15_00,
                    shops = listOf("Lazada", "Shopee", "Grab", "Foodpanda", "Touch 'n Go", "TNG", "MYEG", "Spotify", "Netflix", "Apple Music"), takesReloads = true,
                ),
            ),
        )
    };

    /** [idFor] finds a built-in category, if the user still has it. */
    abstract fun create(idFor: (String) -> Long?): CreditCard
}
