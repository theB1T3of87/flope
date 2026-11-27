plugins {
    id("com.android.application") version "8.13.0" apply false
    id("com.android.library") version "8.13.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// Shared SDK versions consumed by the upstream Groovy library modules.
allprojects {
    extra["compileSdkVersion"] = 36
    extra["minSdkVersion"] = 26
    extra["ndkVer"] = "28.2.13676358"
}
