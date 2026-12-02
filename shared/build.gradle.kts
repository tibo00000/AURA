import java.util.Properties

plugins {
    kotlin("multiplatform")
    id("com.android.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room3") version "3.0.0-alpha01"
    kotlin("plugin.serialization")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        moduleName = "shared"
        browser()
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(compose.components.resources)
                implementation(compose.components.uiToolingPreview)

                // Coroutines
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

                // Room & SQLite
                api("androidx.room3:room3-runtime:3.0.0-alpha01")
                api("androidx.room3:room3-common:3.0.0-alpha01")
                api("androidx.sqlite:sqlite:2.7.0-alpha01")

                // Coil 3 KMP
                api("io.coil-kt.coil3:coil-compose:3.0.0-rc01")
                api("io.coil-kt.coil3:coil-network-ktor3:3.0.0-rc01")

                // Serialization KMP
                api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

                // Ktor for network requests
                api("io.ktor:ktor-client-core:3.0.0")
                implementation("io.ktor:ktor-client-content-negotiation:3.0.0")
                implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.0")
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        val androidMain by getting {
            dependencies {
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")

                // Moteur SQLite C embarqué pour Android
                implementation("androidx.sqlite:sqlite-bundled:2.7.0-alpha01")

                // Ktor client OkHttp engine for Android
                implementation("io.ktor:ktor-client-okhttp:3.0.0")
            }
        }

        val desktopTest by getting {
            resources.srcDir(rootProject.file("contracts/fixtures"))
            dependencies { implementation(kotlin("test-junit")) }
        }

        val desktopMain by getting {
            dependencies {
                val osName = System.getProperty("os.name").lowercase()
                if (osName.contains("win")) {
                    implementation(compose.desktop.windows_x64)
                } else {
                    implementation(compose.desktop.currentOs)
                }

                // Moteur SQLite C embarqué pour le Bureau
                implementation("androidx.sqlite:sqlite-bundled:2.7.0-alpha01")

                // Driver SQLite universel pour JVM Desktop (support natif complet de Windows ARM64 / Snapdragon)
                api("org.xerial:sqlite-jdbc:3.47.1.0")

                // Ktor client OkHttp engine for Desktop
                implementation("io.ktor:ktor-client-okhttp:3.0.0")

                // JavaFX Media for native JNI audio playback
                val classifier = when {
                    osName.contains("win") -> "win"
                    osName.contains("mac") -> {
                        val arch = System.getProperty("os.arch").lowercase()
                        if (arch.contains("aarch64") || arch.contains("arm64")) "mac-aarch64" else "mac"
                    }
                    osName.contains("nix") || osName.contains("nux") -> "linux"
                    else -> "win"
                }
                implementation("org.openjfx:javafx-base:21.0.1")
                implementation("org.openjfx:javafx-base:21.0.1:$classifier")
                implementation("org.openjfx:javafx-graphics:21.0.1")
                implementation("org.openjfx:javafx-graphics:21.0.1:$classifier")
                implementation("org.openjfx:javafx-media:21.0.1")
                implementation("org.openjfx:javafx-media:21.0.1:$classifier")
            }
        }

        val wasmJsMain by getting {
            dependencies {
                implementation("androidx.sqlite:sqlite:2.7.0-alpha01")
                // Moteur HTTP Ktor pour WebAssembly / JS
                implementation("io.ktor:ktor-client-js:3.0.0")
                // APIs DOM et navigateur pour Kotlin 2.1
                implementation("org.jetbrains.kotlinx:kotlinx-browser:0.3")
            }
        }
    }
}

android {
    namespace = "com.aura.music.shared"
    compileSdk = 35
    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    add("kspAndroid", "androidx.room3:room3-compiler:3.0.0-alpha01")
    add("kspDesktop", "androidx.room3:room3-compiler:3.0.0-alpha01")
    add("kspWasmJs", "androidx.room3:room3-compiler:3.0.0-alpha01")
}

val generateBuildConfig by tasks.registering {
    val outputFile = file("src/commonMain/kotlin/com/aura/music/data/network/BuildConfig.kt")
    inputs.file(provider { rootProject.file("local.properties").takeIf { it.exists() } }).optional()
    outputs.file(outputFile)
    
    doLast {
        val localProperties = Properties()
        val localPropertiesFile = rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            localProperties.load(localPropertiesFile.inputStream())
        }
        val apiBaseUrl = localProperties.getProperty("API_BASE_URL") ?: "http://localhost:8000"
        val supabaseUrl = localProperties.getProperty("SUPABASE_URL") ?: ""
        val supabaseAnonKey = localProperties.getProperty("SUPABASE_ANON_KEY") ?: ""
        
        val content = """
            package com.aura.music.data.network
            
            // Generated by Gradle task generateBuildConfig - DO NOT EDIT MANUALLY
            object BuildConfig {
                const val API_BASE_URL = "$apiBaseUrl"
                const val SUPABASE_URL = "$supabaseUrl"
                const val SUPABASE_ANON_KEY = "$supabaseAnonKey"
            }
        """.trimIndent()
        
        outputFile.parentFile.mkdirs()
        outputFile.writeText(content)
    }
}

// Make all compilation and KSP tasks depend on build config generation
tasks.matching { 
    val taskName = it.name
    (taskName.contains("compile", ignoreCase = true) || 
     taskName.contains("ksp", ignoreCase = true) || 
     taskName.contains("generate", ignoreCase = true)) && 
    taskName != "generateBuildConfig"
}.configureEach {
    dependsOn(generateBuildConfig)
}

