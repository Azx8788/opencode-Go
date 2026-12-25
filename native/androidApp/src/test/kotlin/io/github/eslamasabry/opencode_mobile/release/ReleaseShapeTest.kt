package io.github.eslamasabry.opencode_mobile.release

import java.io.File
import java.util.Properties
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Release readiness of the switch build (epic E01; no catalog rows yet, so the story ids name the tests):
 * E01-S01 identity and signing, E01-S08 R8 + keep rules + ABI splits, E01-S03 the draft-only release workflow, and the
 * release tool self-tests (identity gate, scripts/native-release.sh, owner preflight). Read from the checked-in build
 * files, like ReleaseScriptContractTest; the built APK is checked by the Gradle tasks and the identity gate.
 */
class ReleaseShapeTest {
    private val build by lazy { RepoFiles.text("androidApp/build.gradle.kts") }
    private val rules by lazy { RepoFiles.text("androidApp/release-rules.pro") }
    private val workflow by lazy { RepoFiles.rootText(".github/workflows/native-release.yml") }

    /** The `-keep class <name>` lines of release-rules.pro, without comments. */
    private val keptClasses by lazy {
        rules.lines().map { it.substringBefore('#').trim() }
            .mapNotNull { Regex("""^-keep class ([\w.$]+)""").find(it)?.groupValues?.get(1) }.toSet()
    }

    private fun block(text: String, start: String): String {
        val at = text.indexOf(start)
        check(at >= 0) { "no '$start'" }
        var depth = 0
        for (i in text.indexOf('{', at) until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return text.substring(at, i + 1)
            }
        }
        error("unbalanced block at '$start'")
    }

    // ---- E01-S01 ----------------------------------------------------------------------------------------------------

    @Test
    fun `E01-S01 version properties hold the first native release number and a plain 5_0 name`() {
        val props = Properties().apply { RepoFiles.native("version.properties").inputStream().use(::load) }
        assertEquals(2_000_000, props.getProperty("versionCode").toInt(), "the first OpenCode Plus release is 2000000")
        assertEquals("5.0.0", props.getProperty("versionName"))
        assertTrue(Regex("""[3-9]\.\d+\.\d+""").matches(props.getProperty("versionName")), props.getProperty("versionName"))
    }

    @Test
    fun `E01-S01 the switch flavour keeps the Flutter package and the build checks its identity`() {
        val switch = block(build, "create(\"switch\")")
        assertFalse(switch.contains("applicationIdSuffix"), "switch carries the owner-chosen package without a suffix")
        assertTrue(build.contains("const val SWITCH_PACKAGE = \"com.azx8788.opencode.go\""))
        assertTrue(build.contains("const val FIRST_RELEASE_CODE = 2000000"))
        assertTrue(build.contains("tasks.register<VerifyReleaseIdentity>(\"verifySwitchReleaseIdentity\")"))
        assertTrue(build.contains("every split needs the same one"), "all ABI splits must share the versionCode")
    }

    @Test
    fun `V301 only a build marked public carries the plain name and the identity check follows the mark`() {
        val plugin = RepoFiles.text("build-logic/convention/src/main/kotlin/oc/buildlogic/OcAndroidApplicationPlugin.kt")
        assertTrue(plugin.contains("ReleaseVersionName.forBuild("), "the build names itself through the one rule")
        assertTrue(plugin.contains("ReleaseVersionName.isPublicBuild("), "the public mark decides")
        assertTrue(build.contains("publicRelease.set(oc.buildlogic.ReleaseVersionName.isPublicBuild(project))"))
        assertTrue(build.contains("oc.buildlogic.ReleaseVersionName.problems("), "the identity check uses the same rule")
        assertTrue(workflow.contains("-Poc.publicRelease=true"), "the public release workflow marks its build public")
        val script = RepoFiles.rootText("scripts/native-release.sh")
        assertTrue(script.contains("-Poc.publicRelease=\$public_flag"), "the release script marks its build")
        assertTrue(script.contains("is already published as"), "the script refuses a reused name")
    }

    @Test
    fun `E01-S01 release signing reads the lineage key file and keys, and is skipped with a message without it`() {
        // The lookup lives in build-logic (ReleaseKey; its own tests cover the three places with fake files).
        val key = RepoFiles.text("build-logic/convention/src/main/kotlin/oc/buildlogic/ReleaseKey.kt")
        for (name in listOf("storeFile", "storePassword", "keyAlias", "keyPassword")) {
            assertTrue(key.contains("props.getProperty(\"$name\")"), "the native build reads $name")
        }
        assertTrue(key.contains("\"native/key.properties\"") && key.contains("\"android/key.properties\""))
        assertTrue(build.contains("oc.buildlogic.ReleaseKey.locate(named, rootDir.parentFile)"))
        assertTrue(build.contains("OC_KEY_PROPERTIES"))
        assertTrue(build.contains("Release signing skipped:"), "a clear message when no key is configured")
        // The debug-key proof build is opt-in only and the lineage check stays for every real signer.
        assertTrue(build.contains("providers.gradleProperty(\"ocReleaseDebugSigned\").orNull == \"true\""))
        assertTrue(build.contains("6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC"), "official lineage is the legacy OpenCode Plus release cert")
        assertFalse(build.contains("1DE5BF08146F269BCD9EB5C2FFC94469CE4617D37806285955F978A62494D60C"), "upstream owner key is not our lineage")
        assertFalse(build.contains("842284B27AA297FB74CF831779FD16498517E1BC2104451459FEC2EA7AC11D1C"), "upstream CI key is not our lineage")
        assertFalse(build.contains("2D010C2103CB2F78ABAACA690EAD4D45F8003A6C0A02082CD2A2AE62FD18D0EC"), "Legacy CI never signs native")
    }

    @Test
    fun `E01-S01 every install package uses the release signing key and never the test or preview key`() {
        val benchmark = block(build, "create(\"benchmark\")")
        assertTrue(benchmark.contains("releaseSigning.complete"))
        assertTrue(benchmark.contains("signingConfigs.getByName(\"lineage\")"))
        assertTrue(build.contains("setOf(officialCert)"), "release lineage check accepts only the release certificate")
        assertFalse(
            build.contains("setOf(officialCert, testCert)"),
            "release lineage check never falls back to a test cert",
        )
        val ci = RepoFiles.rootText(".github/workflows/native-ci.yml")
        assertFalse(ci.contains("NATIVE_PREVIEW_KEYSTORE_B64"), "preview key secret is retired")
        assertFalse(ci.contains("12de0107"), "old preview key fingerprint is retired")
        assertTrue(ci.contains("6ef379e5e8f4356f2c8f3e0c21290692be6d94bfbc4b34d3bdf54ff089a7effc"))
        assertTrue(ci.contains("OC_KEY_PROPERTIES=\$KEY_PROPERTIES"))
        assertFalse(workflow.contains("TEST_CERT_SECRET"), "test mode never overrides expected cert with test cert")
        assertTrue(workflow.contains("EXPECTED_CERT=\"\$PUBLIC_CI_CERT_SHA256\""))
        assertTrue(workflow.contains("KEYSTORE_B64=\"\$OFFICIAL_KEYSTORE_B64\""))
    }

    // ---- E01-S08 ----------------------------------------------------------------------------------------------------

    @Test
    fun `E01-S08 the release build type runs R8 with resource shrinking and the release rules`() {
        val release = block(build, "getByName(\"release\")")
        assertTrue(release.contains("isMinifyEnabled = true"))
        assertTrue(release.contains("isShrinkResources = true"))
        assertTrue(release.contains("getDefaultProguardFile(\"proguard-android-optimize.txt\"), \"release-rules.pro\""))
        assertFalse(rules.lines().any { it.trim().startsWith("-dontobfuscate") }, "obfuscation stays on in the release")
    }

    @Test
    fun `E01-S08 release ships only arm64-v8a and never x86_64 or a universal APK`() {
        val abi = block(block(build, "splits {"), "abi {")
        assertTrue(abi.contains("reset()"))
        assertTrue(abi.contains("include(\"arm64-v8a\")"))
        assertFalse(abi.contains("x86_64"), "release splits must not include x86_64")
        assertTrue(abi.contains("isUniversalApk = false"))
        assertFalse(abi.contains("isUniversalApk = true"))
        // Release packaging drops 32-bit AND x86_64 libraries so even an unsplit release APK is arm64-only.
        assertTrue(build.contains("variant.packaging.jniLibs.excludes.addAll(\"lib/armeabi-v7a/**\", \"lib/x86/**\", \"lib/x86_64/**\")"))
        // Native library verification always checks arm64-v8a in every APK and refuses an arm64 split with other ABIs.
        assertTrue(build.contains("val abis = listOf(\"arm64-v8a\")"))
        assertTrue(build.contains("an arm64-v8a split also carries"))
    }

    @Test
    fun `E01-S01 flavors are preview and switch only and branding is OpenCode Plus`() {
        assertFalse(build.contains("create(\"dev\")"), "the dev flavor is removed")
        assertFalse(java.io.File(RepoFiles.native("androidApp/src"), "dev").exists())
        assertFalse(java.io.File(RepoFiles.native("androidApp/src"), "devDebug").exists())
        val plugin = RepoFiles.text("build-logic/convention/src/main/kotlin/oc/buildlogic/OcAndroidApplicationPlugin.kt")
        val namespaces = RepoFiles.text("build-logic/convention/src/main/kotlin/oc/buildlogic/Namespaces.kt")
        assertTrue(plugin.contains("applicationId = Namespaces.GO_APPLICATION_ID"))
        assertTrue(namespaces.contains("const val GO_APPLICATION_ID = \"com.azx8788.opencode.go\""))
        assertTrue(namespaces.contains("const val GO_PREVIEW_APPLICATION_ID = \"com.azx8788.opencode.go.preview\""))
        val label = RepoFiles.native("androidApp/src/switch/res/values/strings.xml").readText()
        assertTrue(label.contains(">OpenCode Plus</string>"))
    }

    @Test
    fun `E01-S08 every class the component freeze names keeps its name under R8`() {
        val freeze = RepoFiles.native("quality/config/component-freeze/flutter-2.1.4.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val classes =
            freeze.mapNotNull { (kind, name) ->
                when (kind) {
                    "component" -> name.substringAfter(':')
                    "widget", "tile", "worker" -> name
                    else -> null
                }
            }
        assertTrue(classes.size >= 25, "the freeze list lost its classes: $classes")
        val missing = classes.filter { it !in keptClasses }
        assertEquals(emptyList(), missing, "release-rules.pro must -keep every frozen class")
        // Workers keep their names whatever their package: WorkManager stores them with queued work.
        assertTrue(rules.contains("-keep class * extends androidx.work.ListenableWorker"))
        assertTrue(rules.contains("-keep class * extends android.appwidget.AppWidgetProvider"))
    }

    @Test
    fun `E01-S08 reflected and JNI-bound code, serialization and the Metro graph have rules`() {
        assertTrue(rules.contains("-keep class com.k2fsa.sherpa.onnx.** { *; }"), "sherpa-onnx JNI reads its config classes")
        assertTrue(rules.contains("-keepclassmembers class io.github.eslamasabry.oc.android.voice.speech.KokoroSink"))
        assertTrue(rules.contains("java.lang.Integer invoke(float[]);"))
        assertTrue(rules.contains("-keep class com.termux.terminal.JNI"))
        assertTrue(rules.contains("-keepclassmembers @kotlinx.serialization.Serializable class **"))
        assertTrue(rules.contains("kotlinx.serialization.KSerializer serializer(...);"))
        assertTrue(rules.contains("-keepnames @dev.zacsweers.metro.DependencyGraph class *"))
        // KokoroSink's own comment names this rule; the class must still exist where the rule points.
        assertTrue(
            RepoFiles.native("android/voice/src/main/kotlin/io/github/eslamasabry/oc/android/voice/speech/KokoroSink.kt").isFile
        )
    }

    // ---- E01-S03 ----------------------------------------------------------------------------------------------------

    @Test
    fun `E01-S03 the native release workflow runs only by hand and only makes a draft that is not latest`() {
        val on = workflow.substringAfter("\non:\n").substringBefore("\npermissions:")
        assertTrue(on.contains("workflow_dispatch:"))
        for (trigger in listOf("push:", "pull_request", "schedule:", "release:", "workflow_run:")) {
            assertFalse(on.contains(trigger), "the native release must never start on $trigger")
        }
        assertTrue(workflow.contains("--draft --latest=false"))
        assertFalse(Regex("""--draft=false|--latest(\s|$)|make_latest:\s*true""").containsMatchIn(workflow))
        assertTrue(workflow.contains("Refusing to touch a published release"))
        assertTrue(workflow.contains("native/tool/release/identity_gate.sh --expect-signer \"\$PUBLIC_CI_CERT_SHA256\""))
        assertTrue(workflow.contains("PUBLIC_CI_CERT_SHA256: 6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC"))
        assertTrue(workflow.contains("opencode-plus-\$BUILT_NAME-\$CODE-arm64-v8a.apk"))
        assertTrue(workflow.contains("--plain-release"))
        assertTrue(workflow.contains("--test-build"))
        assertTrue(workflow.contains("opencode-plus-\$BUILT_NAME-\$CODE-arm64-v8a.apk"))
        assertTrue(workflow.contains("mapping-\$BUILT_NAME-\$CODE.txt"))
        assertFalse(workflow.contains("missing+=(FIREBASE_GOOGLE_SERVICES_B64)"), "Firebase secret is optional")
        assertTrue(workflow.contains("SHA256SUMS"))
        assertTrue(workflow.contains("if: always()") && workflow.contains("rm -rf \"\${{ runner.temp }}/native-key.properties\""))
    }

    // ---- release tools ----------------------------------------------------------------------------------------------

    @Test
    fun `E01-S01 E01-S05 E00-S16 the release tool self-tests pass`() {
        val script = File(RepoFiles.native, "tool/release/test/run_tests.sh")
        val process = ProcessBuilder("bash", script.path).directory(RepoFiles.root).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = Thread { process.inputStream.bufferedReader().forEachLine { output.appendLine(it) } }.apply { start() }
        val finished = process.waitFor(3, TimeUnit.MINUTES)
        if (!finished) process.destroyForcibly()
        reader.join(5_000)
        assertTrue(finished, "the self-tests did not finish")
        assertEquals(0, process.exitValue(), output.takeLast(4_000).toString())
        assertTrue(output.contains("PASS: release tools contract"), output.takeLast(2_000).toString())
    }

    @Test
    fun `E01-S05 the release script is dry-run by default and only --go tags or pushes`() {
        val release = RepoFiles.rootText("scripts/native-release.sh")
        assertTrue(release.contains("GO=false"), "the default never commits, tags or pushes")
        assertTrue(release.contains("readonly RELEASE_BRANCH=\"main\""))
        assertTrue(release.contains("git status --porcelain=v1 --untracked-files=all"))
        // Lines that only PRINT (`say "  would run   git tag ..."`, the dry-run block) write nothing; a real git call does.
        val beforeGo =
            release.substringBefore("if \$GO; then").lines().filterNot { it.trimStart().startsWith("say ") }.joinToString("\n")
        assertFalse(Regex("""git (tag|push|commit)""").containsMatchIn(beforeGo), "nothing is written before the --go branch")
        assertTrue(release.contains("allocate --kind release"), "the number comes from the allocator (+10 steps)")
        assertTrue(release.contains("identity_gate.sh"))
    }
}
