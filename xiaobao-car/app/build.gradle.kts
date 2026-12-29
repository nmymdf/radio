plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 小寶車機版（從平板的小寶 2.8 搬過來）作者：ArchieKUO
// -Phooks=true 只給雲端模擬車機測試用
val hooks = (project.findProperty("hooks") as String?) == "true"

android {
    namespace = "app.xiaobao"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.archiekuo.xiaobao"
        minSdk = 21
        targetSdk = 22      // 權限在安裝時就給好，車上不用一個一個按
        versionCode = 37
        versionName = "3.7"
        buildConfigField("boolean", "HOOKS", "$hooks")
        ndk { abiFilters += if (hooks || project.hasProperty("x86")) listOf("x86", "x86_64") else listOf("armeabi-v7a", "arm64-v8a") }
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        // 和車機桌面同一把簽章（車機桌面只接受同簽章的 App 下指令）。
        // 金鑰和密碼不放在這裡，編譯時用車機桌面專案的設定
        val desk = rootProject.file("../carhome/app")
        val conf = File(desk, "build.gradle.kts").readText()
        fun of(k: String) = Regex(k + " = \"([^\"]*)\"").find(conf)!!.groupValues[1]
        create("release") {
            storeFile = File(desk, "carhome.jks")
            storePassword = of("storePassword")
            keyAlias = of("keyAlias")
            keyPassword = of("keyPassword")
            enableV1Signing = true
            enableV2Signing = true
        }
    }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("release") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += listOf("onnx") }
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }
    // 測試用：模擬車機沒有原廠的 TWUtil，放一個假的來記錄送了什麼
    if (hooks) sourceSets.getByName("main").java.srcDir("src/fake/java")
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation(files("libs/sherpa-onnx.aar"))      // 在車機裡認名字用，編譯時下載
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
