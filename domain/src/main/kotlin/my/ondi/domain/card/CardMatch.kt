package my.ondi.domain.card

/** Finds which of the user's cards a payment alert is about, so the cashback tracker counts it without being told. */
object CardMatch {
    /** Each bank by every name its cards, apps and alerts use. */
    private val BANKS = listOf(
        "hlb" to "hong leong|hlbb?|hlisb",
        "maybank" to "maybank(?:2u)?|malayan banking|mbb|m2u|mae",
        "pbb" to "public(?: islamic)? bank|pbb|pbe",
        "cimb" to "cimb",
        "rhb" to "rhb",
        "ambank" to "am ?bank|am ?online",
        "uob" to "uob|united overseas",
        "ocbc" to "ocbc",
        "hsbc" to "hsbc",
        "scb" to "standard chartered|stan ?chart|scb?",
        "alliance" to "alliance",
        "affin" to "affin",
        "bimb" to "bank islam|bimb",
        "rakyat" to "bank rakyat",
        "bsn" to "bsn",
        "gxbank" to "gx ?bank",
        "ryt" to "ryt",
        "aeon" to "aeon",
    ).map { (bank, names) -> bank to Regex("(?<![a-z])(?:$names)(?![a-z])", RegexOption.IGNORE_CASE) }

    /** On so many cards that they don't tell one from another. */
    private val COMMON = setOf(
        "visa", "mastercard", "master", "amex", "american", "express", "credit", "card", "kad", "kredit", "platinum", "gold", "infinite", "signature",
        "world", "elite", "classic", "titanium", "priority", "banking", "bank", "cash", "cashback", "rebate", "prin", "principal", "account", "my", "transaction",
    )
    private const val SAME_BANK = 5

    /**
     * [cardName] is what the alert calls the card, and [bank] whose app it came from. Null when it could be more than one of them,
     * or none: a wrong card would spoil the tracker, and picking the right one is a tap.
     */
    fun find(cardName: String?, bank: String?, cards: List<CreditCard>): Long? {
        val said = words(cardName.orEmpty())
        if ("debit" in said) return null
        val theirs = bankIn(cardName.orEmpty()) ?: bank
        val scores = cards.mapNotNull { c ->
            val mine = bankIn("${c.name} ${c.preset?.bank.orEmpty()}")
            if (theirs != null && mine != null && theirs != mine) return@mapNotNull null
            val shared = words(c.name).filter { it in said }
            c.id to shared.sumOf { if (it in COMMON) 1L else 10L } + if (theirs != null && theirs == mine) SAME_BANK else 0
        }
        val best = scores.maxOfOrNull { it.second } ?: return null
        val nothingToGoBy = theirs == null && said.all { it in COMMON }
        // With one card in the app, a card payment that names no other card was most likely made with it.
        if (best < SAME_BANK) return cards.singleOrNull()?.id?.takeIf { nothingToGoBy }
        return scores.singleOrNull { it.second == best }?.first
    }

    private fun bankIn(text: String): String? = BANKS.firstOrNull { it.second.containsMatchIn(text) }?.first
    private fun words(text: String): Set<String> = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
}
