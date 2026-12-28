plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradle.api)
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.detekt.gradle.plugin)
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.api)
    testImplementation(libs.junit5.params)
    testRuntimeOnly(libs.junit5.engine)
    testRuntimeOnly(libs.junit5.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
}

gradlePlugin {
    plugins {
        register("dependencyFloors") {
            id = "cue.dependency-floors"
            implementationClass = "app.cue.conventions.DependencyFloorsConventionPlugin"
        }
        register("detekt") {
            id = "cue.detekt"
            implementationClass = "app.cue.conventions.DetektConventionPlugin"
        }
        register("junit5") {
            id = "cue.junit5"
            implementationClass = "app.cue.conventions.JUnit5ConventionPlugin"
        }
        register("jvmTarget") {
            id = "cue.jvm-target"
            implementationClass = "app.cue.conventions.JvmTargetConventionPlugin"
        }
        register("licenseAssets") {
            id = "cue.license-assets"
            implementationClass = "app.cue.conventions.LicenseAssetsConventionPlugin"
        }
        register("watchFace") {
            id = "cue.watchface"
            implementationClass = "app.cue.conventions.watchface.WatchFaceConventionPlugin"
        }
        register("manifestVerify") {
            id = "cue.manifest-verify"
            implementationClass = "app.cue.conventions.ManifestVerifyConventionPlugin"
        }
        register("screenshotVerify") {
            id = "cue.screenshot-verify"
            implementationClass = "app.cue.conventions.ScreenshotVerifyConventionPlugin"
        }
    }
}
