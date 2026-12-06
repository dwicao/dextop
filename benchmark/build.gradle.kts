plugins {
    // AGP is already on the buildscript classpath via the root project; requesting a
    // version here fails with "already on the classpath with an unknown version".
    id("com.android.test")
}

androidTest {
    namespace = "com.dextop.benchmark"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        targetProjectPath = ":app"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.junit)
}
