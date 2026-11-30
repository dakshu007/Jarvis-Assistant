plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

tasks.register("verifyAllUnitTests") {
    group = "verification"
    description = "Runs debug unit tests across all modules."
    dependsOn(subprojects.mapNotNull { it.tasks.findByName("testDebugUnitTest") })
}
