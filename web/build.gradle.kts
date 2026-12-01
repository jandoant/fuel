// Fuel web app (milestone S4, docs/multi-device-plan.md): Compose Multiplatform for the browser (wasmJs).
// The maths comes from :core-model, so the web shows the same numbers as the phone. The build output
// (wasmJsBrowserDistribution) is copied into worker/public by the deploy workflow and served by the Worker.
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("fuel-web")
        browser {
            commonWebpackConfig { outputFileName = "fuel-web.js" }
            // Tests run in headless Chrome: Compose's Skia runtime needs a browser, not Node.
            testTask { useKarma { useChromeHeadless() } }
        }
        binaries.executable()
    }

    compilerOptions {
        optIn.add("kotlin.time.ExperimentalTime")
        optIn.add("kotlin.js.ExperimentalWasmJsInterop")
    }

    sourceSets {
        wasmJsMain.dependencies {
            implementation(project(":core-model"))
            implementation(libs.cmp.runtime)
            implementation(libs.cmp.foundation)
            implementation(libs.cmp.ui)
            implementation(libs.cmp.resources)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.js)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.browser)
        }
        wasmJsTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

compose.resources {
    packageOfResClass = "dev.jandoant.fuel.web.res"
    generateResClass = always
}
