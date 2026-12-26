// 글을 저장하고 합치는 규칙. 안드로이드와 상관없는 순수 코틀린이라 핸드폰 없이도 바로 시험할 수 있다.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

// 가짜 드라이브는 화면 시험(app)에서도 함께 쓴다.
sourceSets.test { kotlin.srcDir("src/fake/kotlin") }

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

// PC판의 실제 코드와 이어 보는 시험(PcLoopTest)은 PC판 폴더를 알려 줄 때만 돈다.
tasks.test {
    providers.gradleProperty("jasoseorab.pc").orNull?.let { systemProperty("jasoseorab.pc", it) }
}
