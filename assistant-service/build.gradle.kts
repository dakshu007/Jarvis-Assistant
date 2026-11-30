plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.jarvis.service"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:security"))
    implementation(project(":core:permissions"))
    implementation(project(":core:database"))
    implementation(project(":core:network"))
    implementation(project(":ai-engine"))
    implementation(project(":voice-engine"))
    implementation(project(":wake-word-engine"))
    implementation(project(":memory-engine"))
    implementation(project(":vision-engine"))
    implementation(project(":notification-engine"))
    implementation(project(":device-control"))
    implementation(project(":automation-engine"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
}
