// :android:claude-gateway (Phase 2.2): loopback-only OpenAI Chat/Responses <-> Anthropic Messages bridge
// for Claude Code on this phone. Pure protocol conversion lives in :engine:agents (commonMain); this module
// owns the 127.0.0.1 socket server, random-token auth and the Ktor upstream client from :core:net.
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
    api(project(":engine:agents"))
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:net"))
    implementation(project(":core:security"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit4)
}
