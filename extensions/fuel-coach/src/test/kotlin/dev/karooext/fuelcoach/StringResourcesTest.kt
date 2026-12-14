package dev.karooext.fuelcoach

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Formats every string resource that has a % in it, as getString(id, args) would.
 * A stray "%" (it must be "%%") only fails at runtime on the device, so catch it here.
 */
class StringResourcesTest {
    private val strings = File("src/main/res/values/strings.xml").readText()

    @Test
    fun formattedStringsAllFormat() {
        val entries = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(strings).map { it.groupValues[1] to unescape(it.groupValues[2]) }.toList()
        assertTrue("found the string resources", entries.size > 20)
        // Only strings with a format specifier are formatted; a plain name like
        // "Carb Tank %" is shown as-is by getString(id).
        val formatted = entries.filter { Regex("""%(\d+\$)?[sd]|%%""").containsMatchIn(it.second) }
        assertTrue("found the formatted strings", formatted.size > 10)
        for ((name, text) in formatted) {
            val specs = Regex("""%(\d+)\$([sd])""").findAll(text).associate { it.groupValues[1].toInt() to it.groupValues[2] }
            val args = (1..(specs.keys.maxOrNull() ?: 0)).map { if (specs[it] == "d") 1 else "x" }.toTypedArray()
            try {
                String.format(text, *args)
            } catch (e: java.util.IllegalFormatException) {
                fail("string \"$name\" won't format: $e")
            }
        }
    }

    private fun unescape(s: String) = s.replace("\\\"", "\"").replace("\\'", "'").replace("\\n", "\n")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
}
