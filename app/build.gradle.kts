import com.android.build.api.variant.HasHostTests
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.fitfolio"

    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    val targetAbi = providers.gradleProperty("fitfolioTargetAbi").orNull
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()

    val keystoreProps = Properties().apply {
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.isFile) {
            propsFile.inputStream().use(::load)
        }
    }
    val releaseStorePath = providers.gradleProperty("fitfolioKeystorePath").orNull
        ?: keystoreProps.getProperty("storeFile")
    val releaseStorePassword = providers.gradleProperty("fitfolioKeystorePassword").orNull
        ?: keystoreProps.getProperty("storePassword")
    val releaseKeyAlias = providers.gradleProperty("fitfolioKeyAlias").orNull
        ?: keystoreProps.getProperty("keyAlias")
    val releaseKeyPassword = providers.gradleProperty("fitfolioKeyPassword").orNull
        ?: keystoreProps.getProperty("keyPassword")
    val releaseStoreFile = releaseStorePath
        ?.takeIf { it.isNotBlank() }
        ?.let { rootProject.file(it) }
        ?.takeIf { it.isFile }
    val hasReleaseSigning = releaseStoreFile != null &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    defaultConfig {
        applicationId = "com.fitfolio"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        if (targetAbi.isNotEmpty()) {
            ndk {
                abiFilters.addAll(targetAbi)
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnitPlatform()
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        val sqliteVersion = libs.versions.sqlite.get()
        (variant as? HasHostTests)?.hostTests?.values?.forEach { hostTest ->
            hostTest.runtimeConfiguration.resolutionStrategy.dependencySubstitution {
                substitute(module("androidx.sqlite:sqlite-bundled"))
                    .using(module("androidx.sqlite:sqlite-bundled-jvm:$sqliteVersion"))
            }
        }
        variant.outputs.forEach { output ->
            val apkName = output.versionName.map { versionName ->
                if (variant.buildType == "release") {
                    "Fitfolio-v$versionName.apk"
                } else {
                    "Fitfolio-v$versionName-${variant.name}.apk"
                }
            }
            output.outputFileName.set(apkName)
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:scoring"))
    implementation(project(":core:database"))
    implementation(project(":core:ml"))
    implementation(project(":core:weather"))
    implementation(project(":core:ui"))
    implementation(project(":feature:wardrobe"))
    implementation(project(":feature:morningfeed"))
    implementation(project(":feature:scanner"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:packing"))
    implementation(project(":widget"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.nav3.runtime)
    implementation(libs.nav3.ui)
    implementation(libs.compose.adaptive.navigation3)
    implementation(libs.haze)
    implementation(libs.haze.glass)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.hilt.android)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    implementation(libs.work.ktx)
    implementation(libs.hilt.work)
    implementation(libs.androidx.appfunctions)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)
    ksp(libs.androidx.appfunctions.compiler)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.work.testing)
    testImplementation(libs.androidx.appfunctions.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}
