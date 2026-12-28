import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/*
 * 发布签名材料只从本机 local.properties 读取（该文件已 gitignore，现有 sdk.dir 也在这里）。
 * 约定的四个键（与 sdk.dir 同文件、同风格）：
 *   goodybox.storeFile     keystore 路径（绝对路径，或相对仓库根的路径）
 *   goodybox.storePassword keystore 口令
 *   goodybox.keyAlias      密钥别名
 *   goodybox.keyPassword   密钥口令
 * 四个键缺任意一个 → 不创建 signingConfig，release 仍可 assembleRelease（产物为
 * app-release-unsigned.apk），开发机没有密钥也不阻塞构建；仓库内不留任何密钥字面量。
 * 正式出包时把四个键写进 local.properties 即可，构建脚本本身不用改。
 */
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun localProperty(key: String): String? =
    localProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }

val releaseSigning = listOf(
    "goodybox.storeFile",
    "goodybox.storePassword",
    "goodybox.keyAlias",
    "goodybox.keyPassword",
).associateWith(::localProperty)

val hasReleaseSigning = releaseSigning.values.all { it != null }

android {
    namespace = "com.goodybox.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.goodybox.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.8.0"
    }

    signingConfigs {
        // 四个键齐备才注册 release 签名；缺任一（或值为空白）则根本不创建，绝不用 debug key 顶替
        if (hasReleaseSigning) {
            create("release") {
                // 相对路径按仓库根解析；绝对路径原样使用（Windows 盘符/斜杠两种都吃）
                storeFile = rootProject.file(releaseSigning.getValue("goodybox.storeFile")!!)
                storePassword = releaseSigning.getValue("goodybox.storePassword")
                keyAlias = releaseSigning.getValue("goodybox.keyAlias")
                keyPassword = releaseSigning.getValue("goodybox.keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 混淆 + 资源收缩：R8 全模式（proguard-android-optimize）下体积/启动均受益；
            // 反射面（Retrofit/序列化/Room/Glance/WorkManager）的 keep 规则见 proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 无密钥时不设 signingConfig：产物保持未签名，assemble 照常成功
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            // 存量单测（SyncEngineTest 等）在 JVM 上跑会碰到 android.util.Log 未 mock；
            // 默认值模式让 Log/文本工具类静默返回 0/false/null，不再全红（工单 M2）
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
