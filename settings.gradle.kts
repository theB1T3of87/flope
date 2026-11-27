pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "FoxGirlSupremacy"
include(":app")

// Pinned upstream face-capture implementation. The CI workflow checks this
// source out before Gradle configuration; local builds need the same checkout.
val faceCaptureRoot = file("third_party/VirtualFaceCapture-MNN")
include(":CommonData", ":OpenSeeFaceProcess", ":MediapipeFaceLandmark", ":facecapture-sdk")
project(":CommonData").projectDir = file("$faceCaptureRoot/CommonData")
project(":OpenSeeFaceProcess").projectDir = file("$faceCaptureRoot/OpenSeeFaceProcess")
project(":MediapipeFaceLandmark").projectDir = file("$faceCaptureRoot/MediapipeFaceLandmark")
project(":facecapture-sdk").projectDir = file("$faceCaptureRoot/facecapture-sdk")
