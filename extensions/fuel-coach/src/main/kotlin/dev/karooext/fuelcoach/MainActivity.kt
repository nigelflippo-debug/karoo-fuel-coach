package dev.karooext.fuelcoach

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Log Food: what opening Fuel Coach shows, mid-ride or at a café stop. Preset food
 * buttons, a custom amount, and this ride's list, where any entry (including an
 * alert's automatically counted dose) can be removed. Talks to the running
 * extension service's tracker, which lives in the same process.
 */
class MainActivity : Activity() {
    private val scope = MainScope()
    private lateinit var presets: FoodPresets
    private var customG = 30
    private var shownIntakes: List<Intake>? = null
    private var undo: (() -> Unit)? = null
    private var undoTimeout: Job? = null
    private var autoReturn: Job? = null
    private var editDialog: AlertDialog? = null

    /** Check for a just-counted alert to offer removing, on the first update after opening. */
    private var offerPending = true

    /** Opened by tapping the Fuel Status field mid-ride: go back to the ride when idle. */
    private var fromField = false

    private val presetButtons by lazy {
        listOf(R.id.preset_0, R.id.preset_1, R.id.preset_2, R.id.preset_3, R.id.preset_4, R.id.preset_5).map { findViewById<Button>(it) }
    }
    private val actionButtons by lazy {
        presetButtons + listOf(R.id.custom_minus, R.id.custom_plus, R.id.custom_add).map { findViewById<Button>(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log_food)
        RiderSettingsStore.init(this)
        presets = FoodPresets(this)
        bindPresets()

        findViewById<Button>(R.id.custom_minus).setOnClickListener { stepCustom(-FoodPresets.STEP_G) }
        findViewById<Button>(R.id.custom_plus).setOnClickListener { stepCustom(FoodPresets.STEP_G) }
        findViewById<Button>(R.id.custom_add).setOnClickListener { log(customG, getString(R.string.log_custom_label)) }
        stepCustom(0)
        findViewById<Button>(R.id.undo_button).setOnClickListener {
            val action = undo
            hideUndo()
            action?.invoke()
        }
        findViewById<Button>(R.id.back_button).setOnClickListener { finish() }
        fromField = intent.getBooleanExtra(EXTRA_FROM_FIELD, false)
        val how = findViewById<TextView>(R.id.how_text)
        findViewById<Button>(R.id.how_button).setOnClickListener {
            how.text = howText()
            how.visibility = if (how.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        findViewById<Button>(R.id.settings_button).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Mid-ride (opened from the field) the welcome waits for a calmer moment.
        if (!fromField) showWelcomeOnce()

        scope.launch {
            while (isActive) {
                val tracker = FuelCoachTracker.running
                if (tracker == null) {
                    showNotRunning()
                    delay(1_000)
                    continue
                }
                actionButtons.forEach { it.isEnabled = true }
                // Follow this tracker until the service restarts with a new one.
                tracker.current.takeWhile { FuelCoachTracker.running === tracker }.collect(::render)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        fromField = intent.getBooleanExtra(EXTRA_FROM_FIELD, false)
        offerPending = true
        restartAutoReturn()
    }

    override fun onResume() {
        super.onResume()
        restartAutoReturn()
    }

    override fun onPause() {
        autoReturn?.cancel()
        super.onPause()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        restartAutoReturn()
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Mid-ride, logging should cost two taps: the field, then the food. So when opened
     * from Fuel Status, return to the ride after [AUTO_RETURN_MS] without a touch (not
     * while the grams editor is open). Opened from the app list, it stays.
     */
    private fun restartAutoReturn() {
        autoReturn?.cancel()
        if (!fromField) return
        autoReturn = scope.launch {
            delay(AUTO_RETURN_MS)
            while (editDialog?.isShowing == true) delay(1_000)
            finish()
        }
    }

    private fun bindPresets() {
        presets.all().forEachIndexed { i, p ->
            val b = presetButtons[i]
            b.text = getString(R.string.log_preset, p.label, p.grams)
            b.setOnClickListener { log(p.grams, p.label) }
            b.setOnLongClickListener {
                editPreset(p)
                true
            }
        }
    }

    private fun stepCustom(delta: Int) {
        customG = LogFoodFormat.stepCustom(customG, delta)
        findViewById<TextView>(R.id.custom_grams).text = getString(R.string.log_grams, customG)
        findViewById<Button>(R.id.custom_add).text = getString(R.string.log_add, customG)
    }

    private fun log(grams: Int, label: String) {
        val tracker = FuelCoachTracker.running ?: return showNotRunning()
        val entry = tracker.logIntake(grams.toDouble(), label)
        showUndo(getString(R.string.log_added, label, grams)) { tracker.removeIntake(entry.id) }
    }

    private fun remove(entry: Intake) {
        val tracker = FuelCoachTracker.running ?: return showNotRunning()
        val removed = tracker.removeIntake(entry.id) ?: return
        showUndo(getString(R.string.log_removed, labelOf(removed), LogFoodFormat.grams(removed.grams))) {
            tracker.restoreIntake(removed)
        }
    }

    /** The pinned bottom bar shows the last change with Undo, then goes back to Back to ride. */
    private fun showUndo(message: String, action: () -> Unit) =
        showBar(message, getString(R.string.log_undo), UNDO_MS, action)

    /**
     * Opened soon after an alert counted its dose: offer removing it from the pinned
     * bar, so a skipped alert takes one tap instead of a scroll down the list. Stays
     * until something else replaces it.
     */
    private fun offerAlertRemoval(snap: FuelSnapshot) {
        val now = snap.state.elapsedMs ?: return
        val entry = snap.state.intakes.lastOrNull { it.fromAlert && it.atMs != null && now - it.atMs <= ALERT_OFFER_MS } ?: return
        showBar(getString(R.string.log_alert_offer, LogFoodFormat.grams(entry.grams)), getString(R.string.log_remove_alert), null) {
            remove(entry)
        }
    }

    private fun showBar(message: String, buttonText: String, timeoutMs: Long?, action: () -> Unit) {
        undo = action
        findViewById<TextView>(R.id.undo_text).text = message
        findViewById<Button>(R.id.undo_button).text = buttonText
        findViewById<View>(R.id.undo_row).visibility = View.VISIBLE
        findViewById<View>(R.id.back_button).visibility = View.GONE
        undoTimeout?.cancel()
        if (timeoutMs != null) {
            undoTimeout = scope.launch {
                delay(timeoutMs)
                hideUndo()
            }
        }
    }

    private fun hideUndo() {
        undo = null
        undoTimeout?.cancel()
        findViewById<View>(R.id.undo_row).visibility = View.GONE
        findViewById<View>(R.id.back_button).visibility = View.VISIBLE
    }

    private fun showNotRunning() {
        showStatus(getString(R.string.log_not_running))
        actionButtons.forEach { it.isEnabled = false }
    }

    private fun showStatus(message: String?) {
        findViewById<TextView>(R.id.status_message).apply {
            text = message
            visibility = if (message == null) View.GONE else View.VISIBLE
        }
    }

    private fun render(snap: FuelSnapshot) {
        val d = FuelStatusDisplay.from(snap)
        val riding = snap.state.elapsedMs != null
        showStatus(if (riding) null else getString(R.string.log_summary_no_ride))
        setStat(R.id.stat_eaten, LogFoodFormat.grams(snap.state.eatenG).toString(), " g")
        setStat(R.id.stat_tank, d.tankPercent?.takeIf { riding }?.toString() ?: "--", if (riding && d.tankPercent != null) "%" else "")
        findViewById<TextView>(R.id.stat_tank).setTextColor(
            getColor(
                when (d.tankLevel.takeIf { riding }) {
                    TankLevel.LOW -> R.color.tank_low
                    TankLevel.CRITICAL -> R.color.tank_critical
                    else -> R.color.status_text
                },
            ),
        )
        setStat(R.id.stat_eat_in, if (riding) d.countdown else "--", if (riding) d.countdownUnit else "")
        findViewById<TextView>(R.id.stat_eat_in).setTextColor(getColor(if (riding && d.eatNow) R.color.status_warn else R.color.status_text))
        if (offerPending && riding) {
            offerPending = false
            offerAlertRemoval(snap)
        }
        if (snap.state.intakes != shownIntakes) {
            shownIntakes = snap.state.intakes
            renderList(snap.state.intakes)
        }
    }

    /** A big stat value with its unit at half size, like a Karoo data field. */
    private fun setStat(id: Int, value: String, unit: String) {
        val view = findViewById<TextView>(id)
        val text = SpannableString(value + unit).apply {
            if (unit.isNotEmpty()) setSpan(RelativeSizeSpan(0.5f), value.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (text.toString() == view.text.toString()) return
        view.text = text
        view.post { fitWidth(view) }
    }

    /** Shrinks a one-line stat until it fits its column ("NOW" is wider than "27 min"). */
    private fun fitWidth(view: TextView) {
        val available = view.width - view.paddingLeft - view.paddingRight
        if (available <= 0) return
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, STAT_TEXT_SP)
        val needed = Layout.getDesiredWidth(view.text, view.paint)
        if (needed > available) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.textSize * available / needed * 0.97f)
    }

    private fun renderList(intakes: List<Intake>) {
        val list = findViewById<LinearLayout>(R.id.log_list)
        list.removeAllViews()
        findViewById<View>(R.id.log_empty).visibility = if (intakes.isEmpty()) View.VISIBLE else View.GONE
        val dp = resources.displayMetrics.density
        for (entry in LogFoodFormat.newestFirst(intakes)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (56 * dp).roundToInt())
            }
            fun text(value: String, weight: Float, color: Int, widthDp: Int = 0) = TextView(this).apply {
                this.text = value
                textSize = 16f
                maxLines = 2
                setTextColor(getColor(color))
                layoutParams = LinearLayout.LayoutParams(if (weight > 0) 0 else (widthDp * dp).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT, weight)
            }
            row.addView(text(LogFoodFormat.rideTime(entry.atMs) ?: getString(R.string.log_pre_ride), 0f, R.color.status_subtle, 44))
            // Alert doses in amber, so one you didn't eat is easy to spot and remove.
            row.addView(text(labelOf(entry), 1f, if (entry.fromAlert) R.color.status_warn else R.color.status_text))
            row.addView(text(getString(R.string.log_grams, LogFoodFormat.grams(entry.grams)), 0f, R.color.status_text, 52))
            row.addView(
                compactButton(getString(R.string.log_remove)) { remove(entry) }.apply {
                    contentDescription = getString(R.string.log_remove_description, labelOf(entry))
                    layoutParams = LinearLayout.LayoutParams((48 * dp).roundToInt(), (44 * dp).roundToInt())
                },
            )
            list.addView(row)
        }
    }

    /** A small LogButton built in code: no padding, so short labels stay centred. */
    private fun compactButton(label: String, onClick: () -> Unit) = Button(this, null, 0, R.style.LogButton).apply {
        text = label
        setPadding(0, 0, 0, 0)
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun labelOf(entry: Intake): String = when {
        entry.fromAlert -> getString(R.string.log_alert_label)
        entry.label.isBlank() -> getString(R.string.log_custom_label)
        else -> entry.label
    }

    /** Long-press a preset: change its grams in 5 g steps, without a keyboard. */
    private fun editPreset(p: FoodPreset) {
        var grams = p.grams
        val dp = resources.displayMetrics.density
        val value = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.status_text))
            text = getString(R.string.log_grams, grams)
        }
        fun step(delta: Int) {
            grams = FoodPresets.clampGrams(grams + delta)
            value.text = getString(R.string.log_grams, grams)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).roundToInt(), (8 * dp).roundToInt(), (16 * dp).roundToInt(), 0)
            val size = (56 * dp).roundToInt()
            addView(compactButton(getString(R.string.log_minus)) { step(-FoodPresets.STEP_G) }, size, size)
            addView(value, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(compactButton(getString(R.string.log_plus)) { step(FoodPresets.STEP_G) }, size, size)
        }
        editDialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.log_edit_title, p.label))
            .setView(row)
            .setPositiveButton(R.string.log_save) { _, _ -> presets.setGrams(p.key, grams); bindPresets() }
            .setNeutralButton(R.string.log_reset) { _, _ -> presets.reset(p.key); bindPresets() }
            .setNegativeButton(R.string.log_cancel, null)
            .show()
    }

    /** First launch only: what Fuel Coach is based on, and the two things to set up. */
    private fun showWelcomeOnce() {
        val prefs = getSharedPreferences(APP_PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_WELCOME_SEEN, false)) return
        AlertDialog.Builder(this)
            .setTitle(R.string.welcome_title)
            .setMessage(R.string.welcome_text)
            .setPositiveButton(R.string.welcome_ok, null)
            .setNeutralButton(R.string.welcome_settings) { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setOnDismissListener { prefs.edit().putBoolean(KEY_WELCOME_SEEN, true).apply() }
            .show()
    }

    companion object {
        private const val APP_PREFS = "fuel_app"
        private const val KEY_WELCOME_SEEN = "welcome_seen"

        /** Set on the Intent from the Fuel Status field's tap. */
        const val EXTRA_FROM_FIELD = "dev.karooext.fuelcoach.FROM_FIELD"
        private const val AUTO_RETURN_MS = 6_000L
        private const val UNDO_MS = 8_000L
        /** The stats row's text size (activity_log_food.xml); [fitWidth] shrinks from it. */
        private const val STAT_TEXT_SP = 32f
        /** How recent (ride time) an alert's counted dose must be to offer removing it on opening. */
        private const val ALERT_OFFER_MS = 10 * 60_000L
    }

    private fun howText(): String {
        val c = FuelConfig().with(RiderSettingsStore.settings.value)
        return getString(
            R.string.main_text,
            BuildConfig.VERSION_NAME,
            c.gutLimitGph.roundToInt(),
            (c.replaceShare * 100).roundToInt(),
            c.alertAtG.roundToInt(),
            c.smallServingG.roundToInt(),
            c.largeServingG.roundToInt(),
        )
    }
}
