plugins {
    alias(libs.plugins.android.test)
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
