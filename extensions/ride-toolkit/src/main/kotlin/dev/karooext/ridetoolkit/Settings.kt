package dev.karooext.ridetoolkit

/**
 * Tunables. These are constants for now; move them to SharedPreferences with a
 * settings screen in MainActivity when you want to change them on the device.
 */
object Settings {
    /**
     * W' (anaerobic work capacity) in joules. 15-25 kJ is typical for trained
     * riders. Use the value from your power-duration model (intervals.icu,
     * WKO, Golden Cheetah) if you have one.
     */
    const val W_PRIME_J = 20_000.0
}
