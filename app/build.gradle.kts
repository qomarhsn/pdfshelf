plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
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
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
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

// Room schema export: app/schemas/<Database>/<version>.json, committed for future migration tests (M8).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Offline guarantee: the merged manifest must never contain the INTERNET permission.
val checkNoInternetPermission by tasks.registering {
    val mergedManifest = layout.buildDirectory.file("intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml")
    val marker = layout.buildDirectory.file("intermediates/pdfshelf/checks/no-internet.txt")
    inputs.files(mergedManifest)
    outputs.file(marker)
    doLast {
        // Strip XML comments first so prose can never trip the match.
        val text = mergedManifest.get().asFile.readText().replace(Regex("""<!--.*?-->"""), "")
        if (Regex("""<uses-permission[^>]*android\.permission\.INTERNET""").containsMatchIn(text)) {
            throw GradleException("Merged manifest contains the INTERNET permission. PDFshelf is offline-only.")
        }
        marker.get().asFile.apply { parentFile.mkdirs() }.writeText("ok\n")
    }
}
tasks.matching { it.name == "check" }.configureEach { dependsOn(checkNoInternetPermission) }
tasks.matching { it.name == "assembleDebug" }.configureEach { dependsOn(checkNoInternetPermission) }
checkNoInternetPermission { dependsOn("processDebugManifest") }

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

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
