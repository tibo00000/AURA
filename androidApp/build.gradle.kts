import java.util.Properties
import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("com.google.devtools.ksp")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.aura.music"
    compileSdk = 35

    val localProperties = Properties()
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localProperties.load(localPropertiesFile.inputStream())
    }
    val spotifyClientId = localProperties.getProperty("SPOTIFY_CLIENT_ID", "")
    val supabaseUrl = localProperties.getProperty("SUPABASE_URL", "")
    val supabaseAnonKey = localProperties.getProperty("SUPABASE_ANON_KEY", "")
    val apiBaseUrl = localProperties.getProperty("API_BASE_URL", "http://localhost:8000")

    defaultConfig {
        applicationId = "com.aura.music"
        minSdk = 29
        targetSdk = 35
        versionCode = 20
        versionName = "0.12.2"

        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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
        buildConfig = true
    }

    sourceSets.getByName("test").resources.srcDir(rootProject.file("contracts/fixtures"))

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2") }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Keep the timed search test independent of the JVM state accumulated by Robolectric.
afterEvaluate {
    val functionalTests = tasks.named<Test>("testDebugUnitTest")
    val benchmarkMethod = "com.aura.music.domain.search.LocalSearchEngineTest.testScalability50kTracks"
    val searchScalability = tasks.register<Test>("testDebugSearchScalability") {
        group = "verification"
        description = "Runs the unchanged 50k search benchmark in a dedicated test JVM."
        val original = functionalTests.get()
        dependsOn(original.taskDependencies.getDependencies(original))
        testClassesDirs = original.testClassesDirs
        classpath = original.classpath
        workingDir = original.workingDir
        systemProperties(original.systemProperties)
        javaLauncher.set(original.javaLauncher)
        minHeapSize = original.minHeapSize
        maxHeapSize = original.maxHeapSize
        jvmArgs(original.jvmArgs)
        maxParallelForks = 1
        ignoreFailures = false
        useJUnit()
        filter { includeTestsMatching(benchmarkMethod) }
        reports.junitXml.outputLocation.set(layout.buildDirectory.dir("test-results/$name"))
        reports.html.outputLocation.set(layout.buildDirectory.dir("reports/tests/$name"))
        binaryResultsDirectory.set(layout.buildDirectory.dir("test-results/$name/binary"))
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        mustRunAfter(functionalTests)
    }
    functionalTests.configure {
        filter { excludeTestsMatching(benchmarkMethod) }
        finalizedBy(searchScalability)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    val media3Version = "1.4.1"

    implementation(project(":shared"))

    implementation(composeBom)
    androidTestImplementation(composeBom)
    testImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.navigation:navigation-compose:2.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("org.burnoutcrew.composereorderable:reorderable:0.9.6")
    
    // Room3 runtime
    implementation("androidx.room3:room3-runtime:3.0.0-alpha01")
    implementation("androidx.sqlite:sqlite:2.5.0")

    // Coil3 compose KMP
    implementation("io.coil-kt.coil3:coil-compose:3.0.0-rc01")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.0-rc01")

    // Ktor and serialization KMP
    implementation("io.ktor:ktor-client-core:3.0.0")
    implementation("io.ktor:ktor-client-okhttp:3.0.0")
    implementation("io.ktor:ktor-client-content-negotiation:3.0.0")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Background Sync WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Android Auto Car App Library
    implementation("androidx.car.app:app:1.4.0-rc01")

    // Security Crypto (EncryptedSharedPreferences & Keystore)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Custom Tabs for OAuth PKCE
    implementation("androidx.browser:browser:1.8.0")

    // Unit Tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("io.ktor:ktor-client-mock:3.0.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.sqlite:sqlite-framework:2.7.0-alpha01")
    testImplementation("androidx.compose.ui:ui-test-junit4")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
