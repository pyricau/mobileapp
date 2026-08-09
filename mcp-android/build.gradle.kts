import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Deliberately free of any coredevices dependency: this module is the portable half of
// "MCP over Android ContentProvider" and is meant to be publishable on its own, so that an app
// exposing tools doesn't have to depend on a watch/ring app to do it.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    explicitApi()

    android {
        namespace = "org.modelcontextprotocol.android"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }

        withDeviceTestBuilder {}.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        androidMain.dependencies {
            api(libs.modelcontextprotocol.core)
            api(libs.modelcontextprotocol.client)
            api(libs.modelcontextprotocol.server)
            implementation(libs.serialization)
            implementation(libs.coroutines)
            // AbstractClientTransport exposes KLogger in its protected API, so implementing a
            // transport out of tree needs kotlin-logging directly.
            implementation(libs.kotlin.logging)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.junit)
        }
    }
}

// SampleAppCrossAppTest talks to :mcp-android-sample as a separately installed app, which is the
// only way to exercise a real second uid and real package-visibility filtering. It has to be on
// the device before the tests run, and nothing else would put it there.
tasks.matching { it.name == "connectedAndroidDeviceTest" }.configureEach {
    dependsOn(":mcp-android-sample:installDebug")
}
