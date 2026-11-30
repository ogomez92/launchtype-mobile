plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.oriolgomez.launchtype"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.oriolgomez.launchtype"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    sourceSets["main"].kotlin.srcDir("src/main/kotlin")
    sourceSets["test"].kotlin.srcDir("src/test/kotlin")
    sourceSets["androidTest"].kotlin.srcDir("src/androidTest/kotlin")

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// The desktop app's data (commands, snippets, sounds, timers, alarms,
// settings) rides along as one zip asset and is unpacked into the app's
// Documents folder on first launch. A zip keeps accented file names intact
// where the asset packer would not, and compresses the sounds.
val seedAssets = layout.buildDirectory.dir("generated/seedAssets")

val packSeedData = tasks.register<Zip>("packSeedData") {
    from(layout.projectDirectory.dir("seed"))
    archiveFileName.set("seed.zip")
    destinationDirectory.set(seedAssets)
    entryCompression = ZipEntryCompression.DEFLATED
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

android.sourceSets["main"].assets.srcDir(seedAssets)

tasks.named("preBuild") {
    dependsOn(packSeedData)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.01.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    // The reference Argon2 C implementation behind a JNI shim: the vault's
    // master password is stretched natively on the device. The Kotlin port
    // in crypto/ stays as the fallback and the JVM test oracle.
    implementation("com.lambdapioneer.argon2kt:argon2kt:1.6.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
