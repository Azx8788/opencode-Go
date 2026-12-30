// :android:storage (Phase 3.4): the Storage Access Framework DocumentsProvider that exposes the app's
// private files directory to a file manager the person grants through the system picker.
plugins { id("oc.android.library") }

android {
    testOptions {
        unitTests.isReturnDefaultValues = false
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
