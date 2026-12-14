package dev.karooext.fuelcoach

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.internal.ViewEmitter
import io.hammerhead.karooext.models.UpdateGraphicConfig
import io.hammerhead.karooext.models.ViewConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class TankLevel { OK, LOW, CRITICAL, UNKNOWN }

/** Everything the Fuel Status field shows, already formatted. Plain Kotlin, so it is unit-testable. */
data class FuelStatusDisplay(
    /** Headline value, e.g. "12", "1h05", "NOW" or "--". */
    val countdown: String,
    /** Smaller suffix after the headline, e.g. " min"; empty when none. */
    val countdownUnit: String,
    val eatNow: Boolean,
    /** 0-100, or null when unknown. */
    val tankPercent: Int?,
    val tankG: Int?,
    val tankLevel: TankLevel,
    /** Null before any ride data. */
    val targetGph: Int?,
    val burnGph: Int?,
) {
    companion object {
        fun from(snap: FuelSnapshot?): FuelStatusDisplay {
            val minutes = snap?.minutesToNextEat
            val (countdown, unit) = formatCountdown(minutes)
            val fraction = snap?.tankFraction
            return FuelStatusDisplay(
                countdown = countdown,
                countdownUnit = unit,
                eatNow = minutes != null && minutes <= 0.0,
                tankPercent = fraction?.let { (it * 100).roundToInt().coerceIn(0, 100) },
                tankG = snap?.tankG?.roundToInt(),
                tankLevel = tankLevel(fraction),
                targetGph = snap?.targetRateGph?.roundToInt(),
                burnGph = snap?.state?.burnRateGph?.roundToInt(),
            )
        }

        fun formatCountdown(minutes: Double?): Pair<String, String> = when {
            minutes == null -> "--" to ""
            minutes <= 0.0 -> "NOW" to ""
            minutes < 59.5 -> "${minutes.roundToInt().coerceAtLeast(1)}" to " min"
            minutes < 600 -> {
                val total = minutes.roundToInt()
                "${total / 60}h${(total % 60).toString().padStart(2, '0')}" to ""
            }
            else -> ">10h" to ""
        }

        /** Judged on the rounded percentage, so the colour always agrees with the number shown. */
        fun tankLevel(fraction: Double?): TankLevel {
            val pct = fraction?.let { (it * 100).roundToInt() } ?: return TankLevel.UNKNOWN
            return when {
                pct >= 50 -> TankLevel.OK
                pct >= 25 -> TankLevel.LOW
                else -> TankLevel.CRITICAL
            }
        }

        /** What the field picker shows while you're editing a page. */
        val PREVIEW = FuelStatusDisplay("12", " min", false, 64, 350, TankLevel.OK, 85, 120)
    }
}

/**
 * Graphical field combining the fueling essentials: minutes until the next eat
 * alert as the headline, a colour-coded carb-tank bar, and the target and burn
 * rates. Built from plain RemoteViews (TextViews and ProgressBars), so text stays
 * as sharp as Karoo's own fields and nothing is sent as a bitmap.
 */
class FuelStatusDataType(
    extension: String,
    private val snapshots: () -> Flow<FuelSnapshot?>,
) : DataTypeImpl(extension, TYPE_ID) {

    override fun startView(context: Context, config: ViewConfig, emitter: ViewEmitter) {
        emitter.onNext(UpdateGraphicConfig(showHeader = false))
        val job = CoroutineScope(Dispatchers.IO).launch {
            val displays = if (config.preview) flowOf(FuelStatusDisplay.PREVIEW) else snapshots().map(FuelStatusDisplay::from)
            displays.distinctUntilChanged().collect { d ->
                emitter.updateView(FuelStatusViews.build(context, config, d))
            }
        }
        emitter.setCancellable { job.cancel() }
    }

    companion object {
        const val TYPE_ID = "fuel-status"
    }
}

/**
 * Builds the Fuel Status RemoteViews for a slot. Shared by the data field and the
 * debug-only preview gallery, so the gallery shows exactly what Karoo will draw.
 *
 * Labels stacked left of the headline (or, where it gives a clearly bigger number, on a
 * row above it), the tank bar below, and from a third of the page's height a detail
 * line (the longest variant that fits). Decisions are made by measuring text with the same sizes and typefaces as
 * the layout XML, so nothing wraps, truncates or overflows the slot. The tank text is
 * dropped when the slot is too short or narrow for it, and "min" at half width.
 */
object FuelStatusViews {
    private const val LABEL_SP = 16f
    private const val SMALL_SP = 14f
    private const val PAD_V_DP = 10f // 4dp top + 6dp bottom
    private const val PAD_H_DP = 16f // 8dp each side
    private const val BAR_DP = 14f // 10dp bar + 4dp margin
    private const val DETAIL_MARGIN_DP = 4f
    private const val COLUMN_GAP_DP = 8f

    private class Metrics(context: Context) {
        val dm = context.resources.displayMetrics
        val dp = dm.density
        val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, dm)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = LABEL_SP * sp; typeface = Typeface.DEFAULT_BOLD }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = SMALL_SP * sp }
        val headline = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }

        /** Height of one line of a TextView using [paint] (font padding on, as in the XML). */
        fun lineH(paint: Paint) = paint.fontMetrics.let { it.bottom - it.top }

        /** Headline line height per px of text size (includeFontPadding is off for it). */
        val headlineLinePerPx = headline.apply { textSize = 100f }.fontMetrics.let { (it.descent - it.ascent) / 100f }

        /** Width per px of text size of the headline, with the unit at its 0.4x span. */
        fun headlineWidthPerPx(main: String, unit: String): Float {
            headline.textSize = 100f
            val w = headline.measureText(main)
            headline.textSize = 40f
            return (w + headline.measureText(unit)) / 100f
        }
    }

    private fun openLogFood(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_FROM_FIELD, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun widestLabel(context: Context): String =
        listOf(context.getString(R.string.status_eat_in), context.getString(R.string.status_eat_now)).maxBy { it.length }

    fun build(context: Context, config: ViewConfig, display: FuelStatusDisplay): RemoteViews {
        val m = Metrics(context)
        val (cols, rows) = config.gridSize
        val (vw, vh) = config.viewSize.let { (w, h) -> if (w > 0 && h > 0) w to h else 478 to 126 }
        // Grid is 60 x 60: the detail line appears from a third of the page's height.
        val showDetail = rows >= 20
        val narrow = cols in 1..30
        val innerW = vw - PAD_H_DP * m.dp

        val label = context.getString(if (display.eatNow) R.string.status_eat_now else R.string.status_eat_in)
        val tankText = if (display.tankPercent != null) context.getString(R.string.status_tank, display.tankPercent) else context.getString(R.string.status_tank_unknown)

        var detail: String? = null
        if (showDetail) {
            val target = display.targetGph
            val burn = display.burnGph
            val variants = if (target == null || burn == null) {
                listOf(context.getString(R.string.status_detail_waiting))
            } else {
                listOf(
                    context.getString(R.string.status_detail, target, burn, display.tankG ?: 0),
                    context.getString(R.string.status_detail_medium, target, burn),
                    context.getString(R.string.status_detail_narrow, target),
                )
            }
            detail = variants.firstOrNull { m.small.measureText(it) <= innerW } ?: variants.last()
        }
        val detailH = if (showDetail) m.lineH(m.small) + DETAIL_MARGIN_DP * m.dp else 0f
        val bodyH = vh - (PAD_V_DP + BAR_DP) * m.dp - detailH
        // "min" only at full width; "EAT IN" implies minutes (hours read "1h05").
        val d = if (narrow) display.copy(countdownUnit = "") else display
        // Size for at least two digits, so the number doesn't grow when it drops below 10.
        val sizingText = if (d.countdown.length < 2) "88" else d.countdown
        val widthPerPx = m.headlineWidthPerPx(sizingText, d.countdownUnit)
        val native = (if (config.textSize > 0) config.textSize else 40) * m.sp
        // 6% width slack: text that measures exactly the available width can still wrap.
        fun fit(availW: Float, availH: Float) =
            minOf(native, availW * 0.94f / widthPerPx, availH / m.headlineLinePerPx).coerceAtLeast(12 * m.sp)
        // Texts are sized for their widest values, so nothing resizes as they change.
        val labelW = m.label.measureText(widestLabel(context))
        val tankW = m.small.measureText(context.getString(R.string.status_tank, 100))

        // Side by side: label and tank text stacked left of the headline.
        val sideTank = !narrow && m.lineH(m.label) + m.lineH(m.small) <= bodyH
        val sidePx = fit(innerW - maxOf(labelW, if (sideTank) tankW else 0f) - COLUMN_GAP_DP * m.dp, bodyH)
        // Stacked: label (and tank text, if both fit) on a row above a full-width headline.
        val stackTank = labelW + COLUMN_GAP_DP * m.dp + tankW <= innerW
        val stackPx = fit(innerW, bodyH - m.lineH(m.label))
        // Prefer side by side unless stacking gives a clearly bigger number.
        val stacked = stackPx > sidePx * 1.1f
        val showTankText = if (stacked) stackTank else sideTank
        val headlinePx = if (stacked) stackPx else sidePx

        val v = RemoteViews(context.packageName, if (stacked) R.layout.fuel_status_stacked else R.layout.fuel_status)
        v.setTextViewText(R.id.status_label, label)
        v.setTextViewText(R.id.status_tank_text, tankText)
        v.setViewVisibility(R.id.status_tank_text, if (showTankText) View.VISIBLE else View.GONE)

        val headline = SpannableString(d.countdown + d.countdownUnit).apply {
            if (d.countdownUnit.isNotEmpty()) {
                setSpan(RelativeSizeSpan(0.4f), d.countdown.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        v.setTextViewText(R.id.status_countdown, headline)
        v.setTextViewTextSize(R.id.status_countdown, TypedValue.COMPLEX_UNIT_PX, headlinePx)
        v.setTextColor(R.id.status_countdown, context.getColor(if (d.eatNow) R.color.status_warn else R.color.status_text))

        val bars = mapOf(
            TankLevel.OK to R.id.status_tank_ok,
            TankLevel.LOW to R.id.status_tank_low,
            TankLevel.CRITICAL to R.id.status_tank_critical,
        )
        val shownBar = bars[d.tankLevel] ?: R.id.status_tank_ok // unknown: an empty green bar
        bars.values.forEach { id -> v.setViewVisibility(id, if (id == shownBar) View.VISIBLE else View.GONE) }
        v.setProgressBar(shownBar, 100, d.tankPercent ?: 0, false)

        if (detail != null) {
            v.setTextViewText(R.id.status_detail, detail)
            v.setViewVisibility(R.id.status_detail, View.VISIBLE)
        }
        // Tapping the field opens Log Food. Karoo 3 passes taps on extension fields to
        // their PendingIntents; on a Karoo 2 this is untested. Not in the field picker.
        if (!config.preview) v.setOnClickPendingIntent(R.id.status_root, openLogFood(context))
        return v
    }
}
