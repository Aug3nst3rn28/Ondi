package my.ondi

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import my.ondi.domain.card.CardPreset
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.usecase.CategoryGuess
import my.ondi.ui.common.builtInCategories
import my.ondi.ui.common.builtInTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** A word that is missing in one language would show up in English there, and a missing placeholder would crash the screen it is on. */
class TranslationsTest {
    private val placeholder = Regex("%\\d+\\$[sd]")

    /** Every string of one language. For plurals, the most general form. */
    private fun load(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        return (0 until root.childNodes.length).map { root.childNodes.item(it) }.filterIsInstance<Element>()
            .filter { it.getAttribute("translatable") != "false" }
            .associate { e ->
                val items = e.getElementsByTagName("item")
                val text = if (e.tagName != "plurals") e.textContent
                else (0 until items.length).map { items.item(it) as Element }.single { it.getAttribute("quantity") == "other" }.textContent
                e.getAttribute("name") to text
            }
    }

    @Test fun everyLanguageHasTheSameStringsAndPlaceholders() {
        val english = load("values")
        assertTrue(english.size > 400)
        for (folder in listOf("values-ms", "values-zh")) {
            val other = load(folder)
            assertEquals("missing in $folder", emptySet<String>(), english.keys - other.keys)
            assertEquals("only in $folder", emptySet<String>(), other.keys - english.keys)
            for ((key, text) in english) {
                val translated = other.getValue(key)
                assertTrue("$folder/$key is empty", translated.isNotBlank())
                assertEquals("placeholders of $folder/$key", placeholder.findAll(text).map { it.value }.sorted().toList(), placeholder.findAll(translated).map { it.value }.sorted().toList())
            }
        }
    }

    /** The names offered for a new bill are ordinary text, so the category is guessed from them, whatever the language. */
    @Test fun everyBillOfferedLeadsToItsCategory() {
        val expected = mapOf(
            "pick_rent" to "Rent", "pick_wifi" to "Telco", "pick_phone" to "Telco", "pick_electricity" to "Utilities", "pick_water" to "Utilities",
            "pick_streaming" to "Subscriptions", "pick_parents" to "Family Support", "pick_insurance" to "Healthcare",
        )
        for (folder in listOf("values", "values-ms", "values-zh")) {
            val words = load(folder).filterKeys { it.startsWith("pick_") }
            assertEquals(folder, expected, words.mapValues { CategoryGuess.forBill(it.value) })
        }
    }

    @Test fun everyNameTheAppComesWithIsTranslated() {
        assertEquals(DefaultCategories.all.map { it.name }.toSet(), builtInCategories.keys)
        assertEquals(CardPreset.entries.flatMap { p -> p.create { null }.rules.map { it.name } }.toSet(), builtInTypes.keys)
    }
}
