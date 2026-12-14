package dev.karooext.fuelcoach

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.hammerhead.karooext.models.ViewConfig

/**
 * Debug-only gallery that renders Fuel Status, with the same code Karoo uses, at
 * chosen slot sizes and states, for checking layouts on the device:
 *
 *   adb shell am start -n dev.karooext.fuelcoach/.FuelStatusGalleryActivity \
 *       --es cols 60,30 --es rows 12,15 --es states normal,now [--ez captions false]
 *
 * (scripts/fuel-status-gallery.sh wraps this.) Without captions, slots are stacked
 * from the top of the screen with no gaps, so screenshots can be cropped exactly.
 *
 * Slot pixel sizes and text sizes are those Karoo 2 reported in its logs; sizes it
 * hasn't reported are estimated from them.
 */
class FuelStatusGalleryActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fun list(name: String, default: String) = (intent.getStringExtra(name) ?: default).split(",").map { it.trim() }
        val cols = list("cols", "60").map { it.toInt() }
        val rows = list("rows", "12").map { it.toInt() }
        val states = list("states", "normal")
        val captions = intent.getBooleanExtra("captions", true)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(0x44, 0x44, 0x44))
        }
        for (c in cols) for (r in rows) for (s in states) {
            val display = STATES[s] ?: error("unknown state $s; one of ${STATES.keys}")
            val (w, h) = (WIDTH_PX[c] ?: error("no width for $c cols")) to (HEIGHT_PX[r] ?: error("no height for $r rows"))
            val config = ViewConfig(gridSize = c to r, viewSize = w to h, textSize = textSizeFor(c, r), preview = false)
            if (captions) column.addView(
                TextView(this).apply {
                    text = "${c}x$r (${w}x$h px) $s"
                    setTextColor(Color.LTGRAY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                },
            )
            val slot = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(w, h) }
            slot.addView(FuelStatusViews.build(this, config, display).apply(this, slot))
            column.addView(slot)
        }
        setContentView(ScrollView(this).apply { addView(column, MATCH_PARENT, WRAP_CONTENT) })
    }

    companion object {
        private val WIDTH_PX = mapOf(60 to 478, 30 to 238, 20 to 158)
        // Reported: 12 -> 126, 15 -> 148, 20 -> 202, 25 -> 231. Others estimated.
        private val HEIGHT_PX = mapOf(10 to 105, 12 to 126, 15 to 148, 20 to 202, 25 to 231, 30 to 290, 40 to 390, 60 to 600)

        // Reported (sp): 60 cols: 12 -> 55, 15 -> 69, 20 -> 90, 25 -> 96; 30 cols: 12 -> 41, 15 -> 50.
        private fun textSizeFor(cols: Int, rows: Int): Int {
            val full = when {
                rows <= 10 -> 45
                rows <= 12 -> 55
                rows <= 15 -> 69
                rows <= 20 -> 90
                rows <= 25 -> 96
                else -> 110
            }
            return when (cols) {
                60 -> full
                30 -> (full * 0.75).toInt()
                else -> (full * 0.55).toInt()
            }
        }

        private val STATES = mapOf(
            "normal" to FuelStatusDisplay("12", " min", false, 64, 350, TankLevel.OK, 85, 120),
            "now" to FuelStatusDisplay("NOW", "", true, 41, 225, TankLevel.LOW, 90, 160),
            "hours" to FuelStatusDisplay("1h05", "", false, 30, 165, TankLevel.LOW, 28, 40),
            "critical" to FuelStatusDisplay("8", " min", false, 12, 66, TankLevel.CRITICAL, 90, 210),
            "unknown" to FuelStatusDisplay.from(null),
            "long" to FuelStatusDisplay(">10h", "", false, 100, 550, TankLevel.OK, 0, 0),
        )
    }
}
