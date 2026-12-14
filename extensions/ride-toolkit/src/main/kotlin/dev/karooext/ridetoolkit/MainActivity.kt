package dev.karooext.ridetoolkit

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/**
 * Launcher screen. Karoo doesn't need it to discover the extension, but it gives
 * the app an icon in the Karoo app list and a place for a settings UI later.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                setPadding(32, 32, 32, 32)
                textSize = 18f
                text = getString(
                    R.string.main_text,
                    BuildConfig.VERSION_NAME,
                    Settings.W_PRIME_J / 1000,
                )
            },
        )
    }
}
