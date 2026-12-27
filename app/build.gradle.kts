import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.androidx.room)
}

android {
    namespace = "io.github.daisukikaffuchino.hoshimi"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.daisukikaffuchino.hoshimi"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            isShrinkResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        jniLibs {
            // Single-process PreferenceDataStoreFactory uses SingleProcessCoordinator and never
            // loads MultiProcessDataStoreFactory's libdatastore_shared_counter.so.
            excludes += setOf("**/libdatastore_shared_counter.so")
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.kotlin_module",
                "DebugProbesKt.bin"
            )
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

configurations.configureEach {
    exclude(group = "androidx.preference")
    exclude(group = "androidx.compose.runtime")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.viewpager2)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

abstract class VerifyForbiddenDependenciesTask : DefaultTask() {
    @get:Input
    abstract val resolvedCoordinates: ListProperty<String>

    @TaskAction
    fun verify() {
        val forbiddenPrefixes = listOf(
            "androidx.preference:",
            "androidx.compose.",
            "androidx.camera:",
            "androidx.security:security-crypto",
            "net.zetetic:sqlcipher",
            "net.zetetic:android-database-sqlcipher"
        )
        val resolvedIds = resolvedCoordinates.get().sorted()
        val violations = resolvedIds.filter { coord ->
            forbiddenPrefixes.any { prefix -> coord.startsWith(prefix) }
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Forbidden dependencies detected in releaseRuntimeClasspath:\n" +
                    violations.joinToString(separator = "\n") { "  - $it" }
            )
        }
        logger.lifecycle(
            "[Hoshimi Gate] Forbidden dependency check PASSED (${resolvedIds.size} resolved artifacts, 0 violations)."
        )
    }
}

abstract class VerifyReleaseApkGateTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @TaskAction
    fun verify() {
        val maxApkBytes = (6.0 * 1024 * 1024).toLong() // 6,291,456 bytes
        val apkDir = apkDirectory.get().asFile
        val apks = apkDir.listFiles { file -> file.isFile && file.extension.equals("apk", ignoreCase = true) }
            ?.sortedBy { it.name }
            .orEmpty()

        if (apks.isEmpty()) {
            throw GradleException("No release APK found in ${apkDir.absolutePath}")
        }

        apks.forEach { apk ->
            val sizeBytes = apk.length()
            val sizeMb = sizeBytes / (1024.0 * 1024.0)
            val soEntries = mutableListOf<String>()
            var dexBytes = 0L
            var resBytes = 0L
            var assetsBytes = 0L

            ZipFile(apk).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    val compressed = if (entry.compressedSize >= 0) entry.compressedSize else entry.size
                    if (name.endsWith(".so", ignoreCase = true)) {
                        soEntries += "$name (${entry.size} bytes)"
                    }
                    when {
                        name.endsWith(".dex", ignoreCase = true) -> dexBytes += compressed
                        name.startsWith("res/") || name == "resources.arsc" -> resBytes += compressed
                        name.startsWith("assets/") -> assetsBytes += compressed
                    }
                }
            }

            logger.lifecycle(
                "[Hoshimi Gate] APK=${apk.name} | total=${sizeBytes} B (%.2f MB) | dex=%.1f KB | res=%.1f KB | assets=%.1f KB | .so=${soEntries.size}"
                    .format(sizeMb, dexBytes / 1024.0, resBytes / 1024.0, assetsBytes / 1024.0)
            )

            if (soEntries.isNotEmpty()) {
                throw GradleException(
                    "Release APK ${apk.name} violates ZERO-.so gate! Found ${soEntries.size} native libraries:\n" +
                        soEntries.joinToString("\n") { "  - $it" }
                )
            }
            if (sizeBytes > maxApkBytes) {
                throw GradleException(
                    "Release APK ${apk.name} violates 6.0 MB size gate: %.2f MB ($sizeBytes bytes > $maxApkBytes bytes)"
                        .format(sizeMb)
                )
            }
        }
        logger.lifecycle("[Hoshimi Gate] Release APK size (<= 6.0 MB) and ZERO-.so gate PASSED.")
    }
}

val verifyForbiddenDependencies = tasks.register<VerifyForbiddenDependenciesTask>("verifyForbiddenDependencies") {
    group = "verification"
    description = "Fails the build if any forbidden dependency enters releaseRuntimeClasspath."
    resolvedCoordinates.set(
        configurations.named("releaseRuntimeClasspath").map { config ->
            config.incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion?.let { mv -> "${mv.group}:${mv.name}:${mv.version}" } }
        }
    )
}

val verifyReleaseApkGate = tasks.register<VerifyReleaseApkGateTask>("verifyReleaseApkGate") {
    group = "verification"
    description = "Verifies Release APK is <= 6.0 MB and contains zero .so native libraries."
    dependsOn("assembleRelease", verifyForbiddenDependencies)
    apkDirectory.set(layout.buildDirectory.dir("outputs/apk/release"))
}

tasks.named("check") {
    dependsOn(verifyForbiddenDependencies)
}
