plugins { kotlin("multiplatform") version "2.2.20" }

kotlin {
    jvm()
    iosArm64 {
        binaries.framework {
            baseName = "Kanlu"
            isStatic = true
        }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    sourceSets {
        jvmTest.dependencies { implementation("junit:junit:4.13.2") }
        iosMain { languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi") }
    }
}

tasks.withType<Test> { testLogging.showStandardStreams = true }
