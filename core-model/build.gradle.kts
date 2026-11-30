// Pure Kotlin Multiplatform module: all nutrition and energy maths lives here.
// No Android dependencies allowed (see CLAUDE.md). The same code runs on Android (JVM) and in the browser (wasmJs),
// so phone, tablet and web show identical numbers (docs/multi-device-plan.md, milestone S1).
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)

    jvm {
        testRuns.named("test") {
            executionTask.configure { useJUnitPlatform() }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
    }

    compilerOptions {
        optIn.add("kotlin.time.ExperimentalTime")
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
