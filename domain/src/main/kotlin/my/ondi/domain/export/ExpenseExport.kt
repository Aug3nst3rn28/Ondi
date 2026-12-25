package my.ondi.domain.export

import java.time.Instant
import java.time.format.DateTimeFormatter
import my.ondi.domain.AppTime
import my.ondi.domain.model.Expense
import my.ondi.domain.money.Money

/**
 * Plain, readable exports. Unencrypted by design; the encrypted option is the backup file.
 * Names are written the way the app shows them. Column titles and JSON keys never change, so formulas and scripts keep working.
 */
object ExpenseExport {
    private val HEADER = listOf("id", "date", "time", "amount_myr", "category", "payment_method", "merchant", "note", "tags", "source")
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    fun writeCsv(out: Appendable, expenses: List<Expense>, categoryName: (Long) -> String, paymentName: (Expense) -> String) {
        out.append('\uFEFF') // lets Excel detect UTF-8
        row(out, HEADER)
        for (e in expenses) {
            val t = Instant.ofEpochMilli(e.occurredAt).atZone(AppTime.ZONE)
            row(
                out,
                listOf(
                    e.id.toString(), t.toLocalDate().toString(), t.format(TIME), Money.toPlain(e.amountSen),
                    text(categoryName(e.categoryId)), text(paymentName(e)), text(e.merchant), text(e.note),
                    text(e.tags.joinToString(";")), e.source.name.lowercase(),
                ),
            )
        }
    }

    fun writeJson(out: Appendable, expenses: List<Expense>, exportedAt: Long, categoryName: (Long) -> String, cardName: (Long) -> String?) {
        out.append("{\"format\":\"ondi-expenses\",\"version\":1,\"currency\":\"MYR\",\"exportedAt\":")
        out.append(json(Instant.ofEpochMilli(exportedAt).toString())).append(",\"expenses\":[")
        expenses.forEachIndexed { i, e ->
            if (i > 0) out.append(',')
            out.append("\n{\"id\":${e.id},\"occurredAt\":").append(json(Instant.ofEpochMilli(e.occurredAt).atZone(AppTime.ZONE).toOffsetDateTime().toString()))
            out.append(",\"amountSen\":${e.amountSen},\"category\":").append(json(categoryName(e.categoryId)))
            out.append(",\"paymentMethod\":").append(json(e.paymentMethod.name))
            e.cardId?.let(cardName)?.let { out.append(",\"card\":").append(json(it)) }
            out.append(",\"merchant\":").append(json(e.merchant)).append(",\"note\":").append(json(e.note))
            out.append(",\"tags\":").append(e.tags.joinToString(",", "[", "]") { json(it) })
            out.append(",\"source\":").append(json(e.source.name)).append('}')
        }
        out.append("\n]}\n")
    }

    private fun row(out: Appendable, cells: List<String>) {
        cells.joinTo(out, ",") { c -> if (c.any { it in ",\"\r\n" }) "\"${c.replace("\"", "\"\"")}\"" else c }
        out.append("\r\n")
    }

    /** Merchant names can come from receipts and notifications, so stop spreadsheets running them as formulas. */
    private fun text(s: String): String = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s

    internal fun json(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c < ' ' || c == '\u2028' || c == '\u2029' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
