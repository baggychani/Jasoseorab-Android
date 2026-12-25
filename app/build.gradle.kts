import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 정식 앱의 서명 열쇠는 저장소에 두지 않는다. 있는 곳을 -Pjasoseorab.signing=<signing.properties>로 알려 줄 때만 쓴다.
val signing = providers.gradleProperty("jasoseorab.signing").orNull?.let(::file)

android {
    namespace = "io.github.baggychani.jasoseorab"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "io.github.baggychani.jasoseorab"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (signing != null) create("release") {
            val keys = Properties().apply { signing.inputStream().use(::load) }
            storeFile = signing.resolveSibling(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
    }

    buildTypes {
        // Android Studio에서 실행하면 개발판이 따로 설치된다. 평소 쓰는 앱의 글을 건드리지 않는다.
        debug {
            applicationIdSuffix = ".dev"
            resValue("string", "app_name", "자소서랍 개발판")
        }
        release {
            resValue("string", "app_name", "자소서랍")
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { it.systemProperty("robolectric.pixelCopyRenderMode", "hardware") }
    }

    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

// 가짜 드라이브(core/src/fake)로 PC와 잇는 화면까지 시험한다.
android.sourceSets.getByName("test").kotlin.directories += "../core/src/fake/kotlin"

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    // 구글 계정으로 로그인해 드라이브를 볼 허락을 받는다.
    implementation(libs.play.services.auth)

    // 핸드폰 없이 화면을 눌러 보고 사진을 남기는 시험
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.robolectric)
    debugImplementation(libs.compose.ui.test.manifest)
}
