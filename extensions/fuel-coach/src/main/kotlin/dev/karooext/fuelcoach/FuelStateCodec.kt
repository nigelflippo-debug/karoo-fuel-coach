package dev.karooext.fuelcoach

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Serialises [FuelState] to a single string for SharedPreferences. Plain Kotlin,
 * so it is unit-testable without Android's org.json. Intake labels are URL-encoded,
 * so they can't collide with the separators.
 */
object FuelStateCodec {
    private const val VERSION = "v4"

    fun encode(s: FuelState): String = listOf(
        VERSION,
        s.elapsedMs?.toString() ?: "",
        s.burnedG.toString(),
        s.eatenG.toString(),
        s.deficitG.toString(),
        s.burnRateGph.toString(),
        s.lastAlertMs?.toString() ?: "",
        s.intakes.joinToString(",") { encodeIntake(it) },
        s.depletionG.toString(),
        s.nextIntakeId.toString(),
    ).joinToString(";")

    /** Returns null for anything unreadable, so a bad save is ignored rather than crashing. */
    fun decode(text: String): FuelState? = try {
        val p = text.split(";")
        if (p.size != 10 || p[0] != VERSION) {
            null
        } else {
            FuelState(
                elapsedMs = p[1].toLongOrNull(),
                burnedG = p[2].toDouble(),
                eatenG = p[3].toDouble(),
                deficitG = p[4].toDouble(),
                burnRateGph = p[5].toDouble(),
                lastAlertMs = p[6].toLongOrNull(),
                intakes = if (p[7].isEmpty()) emptyList() else p[7].split(",").map(::decodeIntake),
                depletionG = p[8].toDouble(),
                nextIntakeId = p[9].toLong(),
            )
        }
    } catch (e: NumberFormatException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: IndexOutOfBoundsException) {
        null
    }

    private fun encodeIntake(i: Intake) = listOf(
        i.id.toString(),
        i.grams.toString(),
        i.atMs?.toString() ?: "",
        if (i.fromAlert) "1" else "0",
        URLEncoder.encode(i.label, "UTF-8"),
    ).joinToString(":")

    private fun decodeIntake(text: String): Intake {
        val f = text.split(":")
        require(f.size == 5) { "bad intake" }
        return Intake(
            id = f[0].toLong(),
            grams = f[1].toDouble(),
            atMs = f[2].toLongOrNull(),
            fromAlert = f[3] == "1",
            label = URLDecoder.decode(f[4], "UTF-8"),
        )
    }
}
