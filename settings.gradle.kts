pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

val karooExtRepo = settingsDir.resolve(".deps/m2")
if (!karooExtRepo.resolve("io/hammerhead/karoo-ext").isDirectory) {
    throw GradleException("karoo-ext has not been built yet: run scripts/build-karoo-ext.sh")
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // karoo-ext, built from source by scripts/build-karoo-ext.sh. (Hammerhead
        // publishes it only to GitHub Packages, which needs a token even for
        // public packages; building it avoids that.)
        maven {
            name = "karooExtLocal"
            url = uri(karooExtRepo)
            content { includeGroup("io.hammerhead") }
        }
    }
}

rootProject.name = "karoo-extensions"

include(":core")

// One Gradle module per installable extension app (one APK each).
include(":extensions:ride-toolkit")
include(":extensions:fuel-coach")
