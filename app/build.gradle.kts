import com.android.build.api.dsl.ApkSigningConfig
import com.android.build.api.dsl.ApplicationExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/**
 * The release version, bumped per release (semver). Everything version-related derives from this
 * one constant: [versionCodeFrom] maps it to the integer code, so versionName and versionCode can
 * never drift apart. The mapping (major*100 + minor*10 + patch, so 1.0.0 -> 100, 1.0.1 -> 101,
 * 1.1.0 -> 110, 2.0.0 -> 200) requires single-digit minor and patch components — documented in
 * README.md and AGENTS.md.
 */
val pdfshelfVersionName = "1.0.0"

fun versionCodeFrom(versionName: String): Int {
    val message =
        "versionName must be MAJOR.MINOR.PATCH with a single-digit minor and patch, got \"$versionName\""
    val parts = versionName.split('.')
    require(parts.size == 3) { message }
    val numbers = parts.map { it.toIntOrNull() ?: throw IllegalArgumentException(message) }
    val (major, minor, patch) = numbers
    require(major >= 0 && minor in 0..9 && patch in 0..9) { message }
    return major * 100 + minor * 10 + patch
}

/**
 * Release signing (ARCHITECTURE, Build and release: keys never live in the repo). With the four
 * `pdfshelf.*` Gradle properties present (user-level gradle.properties or CI secrets) the release
 * build is signed with the project key under schemes v2 + v3: minSdk 26 devices verify v2, v3
 * additionally enables key rotation, and v1 JAR signatures are dead weight at that floor (v4 is
 * only for incremental installs). Without the properties the build falls back to the debug key
 * with a loud log line so a local release can still be installed for a device check — a SAFETY
 * NET only; never ship a debug-signed APK (CI or the user-level gradle.properties supply the
 * real properties).
 */
fun ApplicationExtension.releaseSigning(): ApkSigningConfig {
    val keystore = providers.gradleProperty("pdfshelf.keystore").orNull
    val keystorePassword = providers.gradleProperty("pdfshelf.keystore.password").orNull
    val keyAlias = providers.gradleProperty("pdfshelf.keyAlias").orNull
    val keyPassword = providers.gradleProperty("pdfshelf.keyPassword").orNull
    if (keystore == null || keystorePassword == null || keyAlias == null || keyPassword == null) {
        logger.lifecycle("pdfshelf: no release keystore configured, signing the release build with the debug key")
        return signingConfigs.getByName("debug")
    }
    return signingConfigs.create("release") {
        storeFile = file(keystore)
        this.storePassword = keystorePassword
        this.keyAlias = keyAlias
        this.keyPassword = keyPassword
        enableV1Signing = false
        enableV2Signing = true
        enableV3Signing = true
        enableV4Signing = false
    }
}

android {
    namespace = "com.qomarhsn.pdfshelf"
    compileSdk {
        // Only the 37.1 platform is installed; plain `compileSdk = 37` would look for platforms/android-37.
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.qomarhsn.pdfshelf"
        minSdk = 26
        targetSdk = 37
        versionCode = versionCodeFrom(pdfshelfVersionName)
        versionName = pdfshelfVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Per-ABI APKs for direct download plus a universal fallback (all listed in the README).
    // Splits deliberately share the versionCode: they are sideloaded, never delta-patched by a
    // store, and F-Droid builds its own APKs from source (so store-style ABI code offsets would
    // only confuse the versioning scheme documented in README.md / AGENTS.md).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            // R8 shrinking + resource shrinking (ARCHITECTURE, Build and release). Keep rules
            // live in proguard-rules.pro; libraries ship their own consumer rules.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = releaseSigning()
        }
    }

    // F-Droid anti-feature: the encrypted Play "dependencies info" blob stays out of the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // Every user-visible string must live in strings.xml (AGENTS rule 4).
    lint {
        error += "HardcodedText"
    }
}

// Room schema export: app/schemas/<Database>/<version>.json, committed for migration tests.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
// MigrationTestHelper builds an old database from those JSON files, so they ship as test assets.
android.sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

// Offline guarantee (AGENTS.md rule 2, ARCHITECTURE Build and release): every merged manifest
// must stay free of the INTERNET permission, and no main source may use a networking API. Each
// check runs on `check` and before its own assemble task, so a regression fails the build.
// Permissions the app may ever request; anything else means a library started to want more.
val allowedPermissions = setOf(
    // AndroidX registers its runtime receivers under this app-private, signature-level name.
    "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
)

/**
 * Configures a task that verifies every merged manifest of [variant] once they exist (with ABI
 * splits on, each split — and "universal" — has its own merged manifest). The check is inlined
 * in the task action: the configuration cache cannot serialize script-level references.
 */
fun Task.verifyManifestPermissions(variant: String) {
    val capitalized = variant.replaceFirstChar { it.uppercase() }
    val mergedManifests = layout.buildDirectory.dir("intermediates/merged_manifests/$variant/process${capitalized}Manifest")
    val marker = layout.buildDirectory.file("intermediates/pdfshelf/checks/no-permissions-$variant.txt")
    val allowed = allowedPermissions.toList()
    inputs.files(mergedManifests)
    outputs.file(marker)
    dependsOn("process${capitalized}Manifest")
    doLast {
        // Strip XML comments first so prose can never trip the match.
        val usesPermission = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"")
        val manifests = mergedManifests.get().asFileTree
            .matching { include("**/AndroidManifest.xml") }
            .files
            .sortedBy { it.path }
        if (manifests.isEmpty()) {
            throw GradleException("No merged manifest found for the $variant variant.")
        }
        for (manifest in manifests) {
            val text = manifest.readText().replace(Regex("<!--.*?-->"), "")
            val requested = usesPermission.findAll(text).map { match -> match.groupValues[1] }.toList()
            if ("android.permission.INTERNET" in requested) {
                throw GradleException(
                    "${manifest.absolutePath} contains the INTERNET permission. PDFshelf is offline-only.",
                )
            }
            val unexpected = requested.filter { name -> allowed.none { name.endsWith(".$it") } }
            if (unexpected.isNotEmpty()) {
                throw GradleException(
                    "${manifest.absolutePath} requests permissions outside the allowlist ($unexpected). " +
                        "PDFshelf is offline and SAF-only (AGENTS.md rules 2 and 3).",
                )
            }
        }
        marker.get().asFile.apply { parentFile.mkdirs() }.writeText("ok\n")
    }
}

val checkNoInternetPermission by tasks.registering { verifyManifestPermissions("debug") }
val checkNoInternetPermissionRelease by tasks.registering { verifyManifestPermissions("release") }
tasks.matching { it.name == "check" }.configureEach {
    dependsOn(checkNoInternetPermission, checkNoInternetPermissionRelease)
}
tasks.matching { it.name == "assembleDebug" }.configureEach { dependsOn(checkNoInternetPermission) }
tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(checkNoInternetPermissionRelease) }

val checkNoNetworkCode by tasks.registering {
    val sources = fileTree("src/main") { include("**/*.kt", "**/*.java", "**/*.xml") }
    val marker = layout.buildDirectory.file("intermediates/pdfshelf/checks/no-network-code.txt")
    inputs.files(sources)
    outputs.file(marker)
    doLast {
        val forbidden = listOf(
            Regex("""\bjava\.net\.""") to "the java.net package",
            Regex("""\bjavax\.net\.""") to "the javax.net package",
            Regex("""\bandroid\.webkit\.WebView\b""") to "WebView",
            Regex("""\b(okhttp3|retrofit2|com\.android\.volley|io\.ktor)\b""") to "a networking library",
            Regex("""android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE)""") to "a network permission",
            Regex("""\b(HttpURLConnection|URLConnection|ServerSocket|SSLSocketFactory|openConnection\()""") to "a URL or socket API",
        )
        val offenders = sources.files
            .sortedBy { it.path }
            .flatMap { file ->
                file.readLines().withIndex()
                    .filter { line -> forbidden.any { (pattern, _) -> pattern.containsMatchIn(line.value) } }
                    .map { (index, line) ->
                        val what = forbidden.first { (pattern, _) -> pattern.containsMatchIn(line) }.second
                        "${file.path}:${index + 1} uses $what"
                    }
            }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "Networking API found in main sources. PDFshelf is offline-only (AGENTS.md rule 2):\n  " +
                    offenders.joinToString("\n  "),
            )
        }
        marker.get().asFile.apply { parentFile.mkdirs() }.writeText("ok\n")
    }
}
tasks.matching { it.name == "check" }.configureEach { dependsOn(checkNoNetworkCode) }
tasks.matching { it.name.startsWith("assemble") && it.name.endsWith("Debug") }.configureEach { dependsOn(checkNoNetworkCode) }
tasks.matching { it.name.startsWith("assemble") && it.name.endsWith("Release") }.configureEach { dependsOn(checkNoNetworkCode) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.pdfium.android.kt)

    // PdfiumAndroidKt pulls Guava 33.6.0 (CVE-2026-102554, Java-deserialization OOM, not
    // reachable from this app but fixed for free); force the patched line instead.
    constraints {
        implementation(libs.guava)
    }

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
