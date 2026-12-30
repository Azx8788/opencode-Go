// :android:fonts (Phase 3.2): imported font file storage under filesDir/chat_fonts, SFNT/Typeface validation and
// bounded streaming copies (at most 16 files, 32 MiB each). Pure model/selection lives in :engine:settings.
plugins { id("oc.android.library") }

android {
    testOptions {
        unitTests.isReturnDefaultValues = false
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":engine:settings"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
