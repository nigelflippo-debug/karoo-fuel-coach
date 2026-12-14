# Karoo extensions

Android apps that extend Hammerhead Karoo bike computers via karoo-ext. README.md
explains the architecture and the pitfalls; read it before adding features.

- Build env: `source scripts/env.sh` first (user-local JDK 17 and Android SDK). karoo-ext is built from source into `.deps/m2` by `scripts/build-karoo-ext.sh`; GitHub Packages is not used.
- Tests: `./gradlew test`. Keep logic in plain Kotlin classes (WPrimeBalance, FuelLedger, CarbModel) so it is unit-testable without a device.
- An extension's id, its DataType typeIds and its BonusAction actionIds must match between Kotlin constants and `res/xml/extension_info.xml`.
- Ride-long state lives in trackers started from the KarooExtension service's onCreate, not in `DataTypeImpl.startStream` (which stops when the field leaves the screen).
- README screenshots (`docs/screenshots/`, captured with `scripts/screenshot.sh` from the connected Karoo) must be retaken in the same change whenever a field's visuals change.
- The user's Karoo is a Karoo 2 (480x800, density 300). Karoo OS logs each field's `ViewConfig` (gridSize, viewSize px, textSize sp) under the `HHApp` logcat tag, which helps when sizing layouts.
- SDK source for API questions: https://github.com/hammerheadnav/karoo-ext (lib/src/main/kotlin/io/hammerhead/karooext/models).
- Fuel Coach's applicationId `io.github.nigelflippo_debug.fuelcoach` is permanent (the Kotlin namespace stays `dev.karooext.fuelcoach`). Releases are signed with the key in `~/.config/karoo-signing/` (outside the repo, never commit it) and published to the public repo by `scripts/release-fuel-coach.sh`; this private repo's history never goes public. Bump versionCode for every release.
