import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.kacpify.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kacpify.app"
        minSdk = 26
        targetSdk = 36
        val envVerCode = System.getenv("KACPIFY_VERSION_CODE")?.toIntOrNull()
        val envVerName = System.getenv("KACPIFY_VERSION_NAME")?.trim()?.removePrefix("v")?.takeIf { it.isNotBlank() }
        versionCode = envVerCode ?: 2001
        versionName = envVerName ?: "2.0.1"

        buildConfigField("String", "GITHUB_OWNER", "\"Kacpify\"")
        buildConfigField("String", "GITHUB_REPO", "\"kacpify\"")
        buildConfigField(
            "String",
            "LIVE_PRESENCE_DB_URL",
            "\"https://kacpify-live-default-rtdb.europe-west1.firebasedatabase.app\""
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val localKeyEnv = File("${System.getProperty("user.home")}/.kacpify-keys/signing.env")
            val localProps = if (localKeyEnv.exists()) {
                localKeyEnv.readLines(Charsets.UTF_8)
                    .mapNotNull { rawLine ->
                        val line = rawLine.trimStart('\uFEFF').trim()
                        if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
                        val idx = line.indexOf('=')
                        if (idx > 0) {
                            val k = line.substring(0, idx).trim()
                            val v = line.substring(idx + 1).trim().trim('"', '\'')
                            k to v
                        } else null
                    }
                    .toMap()
            } else emptyMap()
            val ksPath = System.getenv("KACPIFY_KEYSTORE_PATH")?.takeIf { it.isNotBlank() } ?: localProps["KACPIFY_KEYSTORE_PATH"]
            val ksPass = System.getenv("KACPIFY_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() } ?: localProps["KACPIFY_KEYSTORE_PASSWORD"]
            val kAlias = System.getenv("KACPIFY_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: localProps["KACPIFY_KEY_ALIAS"]
            val kPass = System.getenv("KACPIFY_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: localProps["KACPIFY_KEY_PASSWORD"]
            val ksFile = ksPath?.let { File(it) }
            if (ksFile != null && ksFile.exists() && !ksPass.isNullOrBlank() && !kAlias.isNullOrBlank()) {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = kAlias
                keyPassword = kPass ?: ksPass
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val relSigning = signingConfigs.getByName("release")
            signingConfig = if (relSigning.storeFile != null) {
                relSigning
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            it.systemProperty(
                "kacpify.liveTests",
                System.getProperty("kacpify.liveTests") ?: "false"
            )
            it.testLogging {
                showStandardStreams = true
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/INDEX.LIST"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.foundation)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.common)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.newpipe.extractor)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
