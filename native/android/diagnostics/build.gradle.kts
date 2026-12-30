// :android:diagnostics (Phase 3.5): private daily JSON-lines app log and the best-effort public mirror under
// OpenCodePlus/logs when All files access is granted. The redacting writer stays the only entry point (AppLog).
plugins { id("oc.android.library") }

android {
    testOptions {
        unitTests.isReturnDefaultValues = false
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core:common"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
