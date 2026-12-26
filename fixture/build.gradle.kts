plugins { id("com.android.application") }

android {
    namespace = "com.lockcanvas.fixture"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.lockcanvas.fixture"
        minSdk = 26
        targetSdk = 35
    }
    flavorDimensions += "source"
    productFlavors {
        create("delivery") { manifestPlaceholders["label"] = "模擬配送" }
        create("chat") {
            applicationIdSuffix = ".chat"
            manifestPlaceholders["label"] = "模擬チャット"
        }
        create("shop") {
            applicationIdSuffix = ".shop"
            manifestPlaceholders["label"] = "模擬ショップ"
        }
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.enable = false }
