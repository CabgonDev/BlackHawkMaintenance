import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
    alias(libs.plugins.kotlinCompose)
    id("blackhawk.entregas")
}

fun composeSurfacesLiteral(raw: String): String {
    val surfaces = raw.splitToSequence(',')
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()
        .toList()
    require(surfaces.all { it.matches(Regex("[a-z][a-z0-9_]*")) }) {
        "Compose surface IDs must be lower snake case, separated by commas."
    }
    return "\"${surfaces.joinToString(",")}\""
}

val signingPropertiesPath = providers.gradleProperty("releaseSigningPropertiesFile").orNull
    ?: providers.environmentVariable("RELEASE_SIGNING_PROPERTIES_FILE").orNull
    ?: "keystore.properties"
val keystorePropsFile = rootProject.file(signingPropertiesPath)
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

val releaseSigningPropertyNames = listOf(
    "storeFile",
    "storePassword",
    "keyAlias",
    "keyPassword",
)
val missingReleaseSigningProperties = releaseSigningPropertyNames.filter { name ->
    keystoreProps.getProperty(name)?.trim().isNullOrEmpty()
}
val releasePackagingRequested = gradle.startParameter.taskNames.any { taskName ->
    taskName.substringAfterLast(':').contains("release", ignoreCase = true) &&
        taskName.substringAfterLast(':').contains(
            Regex("assemble|bundle|package|install", RegexOption.IGNORE_CASE),
        )
}

if (releasePackagingRequested) {
    require(keystorePropsFile.isFile) {
        "Release signing properties are unavailable. Configure releaseSigningPropertiesFile or RELEASE_SIGNING_PROPERTIES_FILE."
    }
    require(missingReleaseSigningProperties.isEmpty()) {
        "Release signing configuration is incomplete. Missing properties: ${missingReleaseSigningProperties.joinToString()}"
    }
    require(file(keystoreProps.getProperty("storeFile").trim()).isFile) {
        "Release signing keystore file is missing or unreadable."
    }
}

// The release assistant builds the candidate first and persists it only after APK verification.
val appVersion = Properties().apply {
    load(providers.fileContents(layout.projectDirectory.file("version.properties")).asText.get().reader())
}
val candidateName = providers.gradleProperty("bhmVersionName").orNull
val candidateCode = providers.gradleProperty("bhmVersionCode").orNull
require((candidateName == null) == (candidateCode == null)) {
    "Supply bhmVersionName and bhmVersionCode together."
}

android {
    namespace = "com.cabgon.blackhawk"
    compileSdk = 37
    compileSdkMinor = 2

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        named("androidTest") {
            // MigrationTestHelper loads exported Room JSON from test assets.
            assets.directories.add("$projectDir/schemas")
        }
    }

    defaultConfig {
        applicationId = "com.cabgon.blackhawk"
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        versionCode = (candidateCode ?: appVersion.getProperty("versionCode")).toInt()
        versionName = candidateName ?: appVersion.getProperty("versionName")

        vectorDrawables.useSupportLibrary = true
        buildConfigField("String", "COMPOSE_SURFACES", "\"\"")

    }

    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField(
                "String",
                "COMPOSE_SURFACES",
                composeSurfacesLiteral(
                    providers.gradleProperty("bhmComposeDevSurfaces").orElse("").get(),
                ),
            )
            buildConfigField("String", "FIREBASE_ENVIRONMENT", "\"dev\"")
            buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"${providers.gradleProperty("firebaseEmulatorHost").orElse("10.0.2.2").get()}\"")
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField(
                "String",
                "COMPOSE_SURFACES",
                composeSurfacesLiteral(
                    providers.gradleProperty("bhmComposeStagingSurfaces").orElse("").get(),
                ),
            )
            buildConfigField("String", "FIREBASE_ENVIRONMENT", "\"staging\"")
            buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"${providers.gradleProperty("firebaseEmulatorHost").orElse("10.0.2.2").get()}\"")
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
        create("prod") {
            dimension = "environment"
            buildConfigField(
                "String",
                "COMPOSE_SURFACES",
                composeSurfacesLiteral(
                    providers.gradleProperty("bhmComposeProdSurfaces").orElse("").get(),
                ),
            )
            buildConfigField("String", "FIREBASE_ENVIRONMENT", "\"prod\"")
            buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"\"")
            manifestPlaceholders["usesCleartextTraffic"] = "false"
        }
    }

    signingConfigs {
        create("release") {
            val storeFilePath = keystoreProps.getProperty("storeFile") ?: ""
            if (storeFilePath.isNotBlank()) {
                storeFile = file(storeFilePath)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            isJniDebuggable = false
        }

        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("release")

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    lint {
        // Room/KSP generated sources are implementation details of the
        // compiler and are not application-authored lint input.
        checkGeneratedSources = false
        // AGP 9.5.2 reports Room's generated androidx internals as
        // RestrictedApi errors because the app group is not androidx.*.
        // No authored RestrictedApi calls are currently present; revisit
        // this suppression when the AGP/Room lint integration changes.
        disable += "RestrictedApi"
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/**",
            "okhttp3/**",
            "kotlin/**"
        )
    }
}

androidComponents {
    beforeVariants { variant ->
        val production = variant.productFlavors.any { (_, flavor) -> flavor == "prod" }
        // Production has no debug variant; local flavors cannot be signed releases.
        val excludedBuildType = if (production) "debug" else "release"
        if (variant.buildType == excludedBuildType) {
            variant.enable = false
        }
    }
}

// Room 2.8.5 migration bundles require the 1.8 serialization runtime. Keep
// every Android variant on the same binary-compatible version.
configurations.configureEach {
    resolutionStrategy.force(
        "org.jetbrains.kotlinx:kotlinx-serialization-bom:1.8.1",
        "org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1",
        "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.8.1",
        "org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1",
        "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.8.1"
    )
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.incremental", "true")
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.withType<Test>().configureEach {
    maxParallelForks = 1
    minHeapSize = "32m"
    maxHeapSize = "256m"
}

dependencies {
    listOf(configurations.implementation, configurations.androidTestImplementation).forEach { scope ->
        add(scope.name, platform(libs.compose.bom))
    }
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    // Preview annotations are referenced from main sources, but tooling is not packaged in release.
    compileOnly(libs.compose.ui.preview)
    debugImplementation(libs.compose.ui.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.espresso.core)

    listOf(configurations.testImplementation, configurations.androidTestImplementation).forEach { scope ->
        add(scope.name, libs.junit)
    }
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    // Room 2.8 migration bundles are serialized with kotlinx.serialization 1.8.x.
    androidTestImplementation(libs.kotlinx.serialization.json)
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.recyclerview)
    implementation(libs.coreKtx)
    implementation(libs.fragmentKtx)
    implementation(libs.lottie)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.activity)
    implementation(libs.biometric)
    ksp(libs.room.compiler)


    implementation(libs.androidxPdfViewerFragment)
    implementation(libs.sqliteAndroid)
    implementation(libs.mlkitTranslate)

    implementation(libs.retrofit)
    implementation(libs.okhttp)
    implementation(libs.moshiKotlin)
    ksp(libs.moshi.codegen)
    implementation(libs.jsoup)
    implementation(libs.retrofitScalars)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth.ktx)
    implementation(libs.firebase.firestore.ktx)
    implementation(libs.firebase.storage.ktx)
    implementation(libs.firebase.remoteconfig.ktx)
    implementation(libs.firebase.functions.ktx)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.appcheck.recaptcha)

    implementation(libs.swiperefreshlayout)
    implementation(libs.localbroadcastmanager)

    implementation(libs.core.splashscreen)
    implementation(libs.lightcompressor)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.ui.compose)
}
