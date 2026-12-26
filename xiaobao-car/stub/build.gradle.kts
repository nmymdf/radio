plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
// 替身 App：只在模擬車機測試用，記錄收到什麼指令
android {
    namespace = "stub.app"
    compileSdk = 34
    defaultConfig { minSdk = 21; targetSdk = 28; versionCode = 1; versionName = "1" }
    flavorDimensions += "who"
    productFlavors {
        listOf(Triple("amap", "com.autonavi.amapauto", "高德地图"), Triple("youtube", "com.google.android.youtube", "YouTube"), Triple("tube", "app.revanced.android.youtube", "YouTube"), Triple("game", "com.test.game", "小遊戲"),
            Triple("shield", "test.shield", "神盾測速照相"), Triple("phone", "test.btphone", "蓝牙电话"), Triple("fm", "test.fmradio", "收音机")).forEach { (n, id, label) ->
            create(n) { dimension = "who"; applicationId = id; manifestPlaceholders["label"] = label }
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
