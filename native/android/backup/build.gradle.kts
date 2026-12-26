// :android:backup (Phase 2.3): v2 whole-device backup export/import safety rules and ZIP IO.
// Pure policy (manifest, path validation, conflict decisions, server config merge) lives in plain Kotlin
// classes here; java.util.zip and file IO stay in this Android module so engine commonMain stays JVM-free.
plugins { id("oc.android.library") }

android {
    testOptions { unitTests.isReturnDefaultValues = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core:common"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit4)
}
