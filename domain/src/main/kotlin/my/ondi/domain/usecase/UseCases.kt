package my.ondi.domain.usecase

import java.time.Clock
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.analytics.Analytics
import my.ondi.domain.analytics.MonthSummary
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.capture.DuplicateDetector
import my.ondi.domain.capture.KnownPaymentApps
import my.ondi.domain.capture.MatchStrength
import my.ondi.domain.capture.NotificationParser
import my.ondi.domain.capture.ParseResult
import my.ondi.domain.capture.RawNotification
import my.ondi.domain.capture.SamePurchase
import my.ondi.domain.card.CardBill
import my.ondi.domain.card.CardBillCheck
import my.ondi.domain.card.CardMatch
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Sen
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.BudgetRepository
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.Captured
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.repository.InstallmentRepository
import my.ondi.domain.repository.PendingCapture

class ObserveMonthSummary(
    private val expenses: ExpenseRepository,
    private val budgets: BudgetRepository,
    private val installments: InstallmentRepository,
    private val bills: BillRepository,
    private val clock: Clock,
) {
    operator fun invoke(month: YearMonth): Flow<MonthSummary> {
        val kept = Retention.fullMonths(AppTime.today(clock))
        val from = AppTime.startOfDay(kept.first().atDay(1))
        val to = AppTime.startOfDay(kept.last().plusMonths(1).atDay(1))
        return combine(
            expenses.observe(ExpenseFilter(fromMillis = from, toMillis = to)),
            budgets.observe(month),
            installments.observe(),
            bills.observe(),
        ) { list, budget, plans, bills ->
            Analytics.monthSummary(month, AppTime.today(clock), list, budget, plans.map { it.plan to it.postings }, bills)
        }
    }
}

/** Notification -> pending queue. The raw text goes out of scope here and is never stored. */
class CapturePayment(private val parser: NotificationParser, private val captures: CaptureRepository, private val cards: CardRepository) {
    suspend operator fun invoke(raw: RawNotification, appLabel: String): Captured {
        val p = parser.parse(raw) as? ParseResult.Payment ?: return Captured.Skipped
        val byCard = p.paymentMethod == PaymentMethod.CREDIT_CARD || p.paymentMethod == PaymentMethod.SAMSUNG_WALLET
        val card = if (byCard) CardMatch.find(p.cardName, KnownPaymentApps.find(raw.packageName)?.bank, cards.observeAll().first()) else null
        return captures.add(
            PendingCapture(
                0, raw.packageName, appLabel, p.amountSen, p.merchant, p.reference,
                if (card != null) PaymentMethod.CREDIT_CARD else p.paymentMethod, card, raw.postedAt, p.fingerprint,
            ),
        )
    }
}

data class DuplicateHint(val strength: MatchStrength, val expense: Expense)

/** One payment to review. [ids] are all the alerts about it, and [capture] is what they say together. */
data class PendingReview(val capture: PendingCapture, val ids: List<Long>, val suggestedCategoryId: Long, val duplicate: DuplicateHint?)

/** Duplicates are checked when shown, not when captured, so entries typed in afterwards are caught too. */
class ObservePendingReviews(
    private val captures: CaptureRepository,
    private val expenses: ExpenseRepository,
    private val categories: CategoryRepository,
    private val bills: BillRepository,
) {
    /** Newest first. [apart] holds alerts the user said are payments of their own. */
    operator fun invoke(apart: Flow<Set<Long>> = flowOf(emptySet())): Flow<List<PendingReview>> =
        combine(captures.observePending(), expenses.changes(), categories.observeAll(), bills.observe(), apart) { p, _, c, b, a -> Triple(SamePurchase.group(p, a), c, b) }
            .map { (groups, cats, bills) -> groups.map { review(SamePurchase.merge(it), it.map(PendingCapture::id), cats, bills) }.asReversed() }

    private suspend fun review(c: PendingCapture, ids: List<Long>, cats: List<Category>, bills: List<MonthlyBill>): PendingReview {
        val active = cats.filter { !it.archived }
        val byShop = c.merchant?.let { expenses.lastCategoryFor(it) }?.takeIf { id -> active.any { it.id == id } }
            ?: CategoryGuess.forMerchant(c.merchant.orEmpty())?.let { n -> active.firstOrNull { it.name == n }?.id }
        val match = DuplicateDetector.find(
            c.amountSen, c.postedAt, c.merchant, expenses.duplicateCandidates(c.postedAt, DuplicateDetector.WINDOW_MS), byShop,
        )
        // A bill paid a little early. Under the bill's own category, it is recognised when the payment date comes.
        val byBill = bills.firstOrNull { !it.paused && !it.isCardBill && it.amountSen == c.amountSen && AppTime.noon(it.nextDue) - c.postedAt in 0..DuplicateDetector.WINDOW_MS }
            ?.categoryId?.takeIf { id -> active.any { it.id == id } }
        val suggested = byShop ?: byBill ?: categories.idFor(DefaultCategories.MISC)
        // Alerts about one purchase were joined already, so what another alert recorded is most likely a purchase of its own.
        val hint = match?.let { m -> expenses.get(m.expenseId)?.let { DuplicateHint(if (it.source == ExpenseSource.NOTIFICATION) MatchStrength.POSSIBLE else m.strength, it) } }
        return PendingReview(c, ids, suggested, hint)
    }
}

class ConfirmCapture(private val captures: CaptureRepository, private val cards: CardRepository) {
    /** The new expense, or null when the payment was already handled. */
    suspend operator fun invoke(
        r: PendingReview, categoryId: Long = r.suggestedCategoryId, method: PaymentMethod = r.capture.paymentMethod, cardId: Long? = r.capture.cardId,
    ): Long? = captures.confirm(
        r.ids,
        Expense(
            amountSen = r.capture.amountSen, categoryId = categoryId, paymentMethod = method, occurredAt = r.capture.postedAt,
            merchant = r.capture.merchant.orEmpty(), note = r.capture.reference?.let { "Ref $it" }.orEmpty(), source = ExpenseSource.NOTIFICATION,
            cardId = cardId?.takeIf { cards.get(it) != null },
        ),
    )
}

class CheckManualDuplicate(private val expenses: ExpenseRepository) {
    suspend operator fun invoke(amountSen: Sen, occurredAt: Long, merchant: String, categoryId: Long? = null): Expense? =
        DuplicateDetector.find(amountSen, occurredAt, merchant, expenses.duplicateCandidates(occurredAt, DuplicateDetector.WINDOW_MS), categoryId)
            ?.takeIf { it.strength == MatchStrength.LIKELY }?.let { expenses.get(it.expenseId) }
}

/** Whether a new entry looks like the payment of a credit card bill, which would count what was bought with the card twice. */
class CheckCardBill(private val expenses: ExpenseRepository, private val cards: CardRepository) {
    suspend operator fun invoke(amountSen: Sen, occurredAt: Long, merchant: String): Boolean {
        val mine = cards.observeAll().first()
        if (CardBill.isNamedIn(merchant, mine.map { it.name })) return true
        val recorded = expenses.observe(ExpenseFilter(toMillis = occurredAt)).first()
        return CardBill.isMonthTotal(amountSen, AppTime.dateOf(occurredAt), recorded, mine)
    }

    /** What is recorded already of the bill that [merchant] names. @param cardId the user's own choice of card. @param id the payment, when it is saved already. */
    suspend fun compare(occurredAt: Long, merchant: String, cardId: Long?, id: Long): CardBillCheck {
        val mine = cards.observeAll().first()
        val card = mine.firstOrNull { it.id == cardId } ?: CardBill.cardFor(merchant, mine)
        return CardBill.check(occurredAt, card, expenses.observe(ExpenseFilter()).first(), mine, id)
    }
}

/** Keyword first guess for new merchants and receipt lines. The user's own history always wins over this. */
object CategoryGuess {
    private val rules = listOf(
        "Parking" to "parking|parkir|flexiparking|touch ?n ?park",
        // Before Fuel, so Shell Recharge isn't taken for petrol.
        "EV Charging" to "chargev|chargesini|jomcharge|gentari|dc handal|shell recharge|ev charg(?:e|er|ers|ing)",
        "Tolls" to "toll|tolls|tol|plus|ldp|duke|akleh|smarttag|rfid|lebuhraya",
        "Fuel" to "petronas|shell|petron|caltex|bhp|bhpetrol|setel|ron ?9[57]|diesel",
        "Groceries" to "aeon|lotus|mydin|econsave|jaya grocer|village grocer|nsk|giant|speedmart|speed mart|kk mart|7[- ]?eleven|mynews|family ?mart|rosyam|cold storage|hero market|pasaraya|pasar|beras|telur|susu|milo|gula|minyak|roti gardenia",
        "Mamak" to "mamak|nasi kandar|roti canai|tosai",
        "Dining" to "restoran|rest(?:au|a|o|u)rant|kopitiam|cafe|kafe|coffee|tealive|zus|chagee|mixue|starbucks|mcd|mcdonald|kfc|subway|domino|pizza hut|marrybrown|secret recipe|oldtown|sushi|bakery|bistro|steamboat|nasi|mee|teh|kopi|ayam|roti|laksa|gerai|warung|grabfood|foodpanda",
        "Telco" to "unifi|maxis|celcom|digi|celcomdigi|u mobile|umobile|yes 5g|hotlink|tune talk|redone|mobile plan|postpaid|prepaid",
        "Utilities" to "tnb|tenaga|syabas|air selangor|indah water",
        "Rent" to "(?:room|house|home|condo|apartment) rent(?:al)?|sewa|rent",
        "Healthcare" to "klinik|clinic|farmasi|pharmacy|watsons|guardian|hospital|dental|panadol",
        "Subscriptions" to "netflix|spotify|youtube|icloud|google one|disney|astro",
        "Shopping" to "shopee|lazada|taobao|temu|pinduoduo|tiktok shop|uniqlo|ikea|mr\\.? ?d\\.?i\\.?y|decathlon|daiso|eco[- ]?shop|padini|zalora|popular|h&m",
    ).compiled()

    /** What people call their monthly bills, in all three languages. Too loose for shops and receipts, where "air" is a drink. */
    private val billRules = listOf(
        "Telco" to "wi-?fi|internet|broadband|jalur lebar|fibre|phone|handphone|telefon|mobile|电话费?|手机|网络|网费|宽带",
        "Utilities" to "electric|electricity|elektrik|water|air|gas|sewerage|pembetungan|sesb|sarawak energy|水费|电费|水电|煤气",
        "Family Support" to "parents?|mum|mom|dad|mak|emak|ayah|abah|ibu|bapa|家用|父母|爸妈?|妈妈?",
        "Subscriptions" to "streaming|penstriman|subscription|langganan|gym|gim|membership|keahlian|订阅|会员|健身房?",
        "Healthcare" to "insurance|insurans|takaful|保险",
        "Housing" to "maintenance|penyelenggaraan|sinking fund|home loan|housing loan|mortgage|pinjaman rumah|管理费|房贷",
        "Rent" to "rental|房租|租金",
    ).compiled()

    private fun List<Pair<String, String>>.compiled() = map { (cat, words) -> cat to Regex("(?<![a-z])(?:$words)(?![a-z])", RegexOption.IGNORE_CASE) }

    val names: List<String> get() = (rules + billRules).map { it.first }.distinct()

    fun forMerchant(text: String): String? = rules.firstOrNull { it.second.containsMatchIn(text) }?.first

    fun forBill(name: String): String? = forMerchant(name) ?: billRules.firstOrNull { it.second.containsMatchIn(name) }?.first
}
