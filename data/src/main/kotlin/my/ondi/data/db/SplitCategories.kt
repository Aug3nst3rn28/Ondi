package my.ondi.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import my.ondi.data.repo.nameKey
import my.ondi.domain.usecase.CategoryGuess

/**
 * Version 3 to 4: the categories that covered two things ("EV Charging & Tolls") become one each. No table changes.
 *
 * The old category is renamed to the first half and keeps its records, plans and look. The other halves are added after it, and
 * only records whose merchant clearly belongs there move over. Anything uncertain stays put for the user to sort.
 * A category the user renamed, archived or deleted is left alone.
 */
internal object SplitCategories : Migration(3, 4) {
    private class Part(val name: String, val icon: String, val argb: Long)
    private class Split(val old: String, val first: String, val rest: List<Part>)

    private val splits = listOf(
        Split("Dining & Mamak", "Dining", listOf(Part("Mamak", "🍛", 0xFFE2574C))),
        Split("EV Charging & Tolls", "EV Charging", listOf(Part("Tolls", "🛣️", 0xFF5F7A8A), Part("Parking", "🅿️", 0xFF2A62C9))),
        Split("Utilities & Telco", "Utilities", listOf(Part("Telco", "📶", 0xFFC04BD0))),
        Split("Housing & Rent", "Housing", listOf(Part("Rent", "🔑", 0xFFB0703A))),
    )

    override fun migrate(db: SupportSQLiteDatabase) = splits.forEach { split(db, it) }

    private fun split(db: SupportSQLiteDatabase, s: Split) {
        val (id, order) = db.pairs("SELECT id, sortOrder FROM categories WHERE archived = 0 AND nameKey = ?", nameKey(s.old)) { it.toLong() }.firstOrNull() ?: return
        // OR IGNORE: the user may already have made a category with this name. Then the old name simply stays.
        db.execSQL("UPDATE OR IGNORE categories SET name = ?, nameKey = ? WHERE id = ?", arrayOf<Any?>(s.first, nameKey(s.first), id))
        // The plate of curry moves on to Mamak.
        if (s.first == "Dining") db.execSQL("UPDATE categories SET icon = ? WHERE id = ? AND icon = ?", arrayOf<Any?>("🍽️", id, "🍛"))
        db.execSQL("UPDATE categories SET sortOrder = sortOrder + ? WHERE sortOrder > ?", arrayOf<Any?>(s.rest.size, order))
        s.rest.forEachIndexed { i, p ->
            db.execSQL(
                "INSERT OR IGNORE INTO categories (name, nameKey, icon, colorArgb, archived, sortOrder) VALUES (?, ?, ?, ?, 0, ?)",
                arrayOf<Any?>(p.name, nameKey(p.name), p.icon, p.argb.toInt(), order + 1 + i),
            )
        }
        val target = s.rest.mapNotNull { p ->
            db.pairs("SELECT id, name FROM categories WHERE archived = 0 AND nameKey = ?", nameKey(p.name)) { it }.firstOrNull()?.let { p.name to it.first }
        }.toMap()
        // Installment payments stay with their plan's category.
        move(db, "expenses", target, db.pairs("SELECT id, merchant FROM expenses WHERE source != 'INSTALLMENT' AND categoryId = ?", id) { it })
        move(db, "receipt_items", target, db.pairs("SELECT i.id, r.merchant FROM receipt_items i JOIN receipts r ON r.id = i.receiptId WHERE i.categoryId = ?", id) { it })
    }

    private fun move(db: SupportSQLiteDatabase, table: String, target: Map<String, Long>, rows: List<Pair<Long, String>>) = rows.forEach { (row, merchant) ->
        val to = CategoryGuess.forMerchant(merchant)?.let(target::get)
        if (to != null) db.execSQL("UPDATE $table SET categoryId = ? WHERE id = ?", arrayOf<Any?>(to, row))
    }

    /** Reads everything first, so nothing is updated while its cursor is still open. */
    private fun <T> SupportSQLiteDatabase.pairs(sql: String, arg: Any, second: (String) -> T): List<Pair<Long, T>> =
        query(sql, arrayOf(arg)).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to second(c.getString(1))) } }
}
