plugins {
    id("com.android.application")
}

// Versioning: versionName is the single source of truth and versionCode is derived from it
// as major*1000000 + minor*10000 + patch*100 + build (minor and patch must be <= 99).
//   CI/tag build : -PCI_VERSION_NAME=0.3.5  (passed by build-release.yml from the git tag)
//   CI/dispatch  : -PCI_VERSION_NAME=0.3.5-1-ga07866c (git describe; never published)
//   Local build  : derived from `git describe --tags --match v[0-9]*`, so it matches CI
//   No git/tags  : 0.0.0-dev (versionCode 1)
// build is the number of commits since the tag, read from a git describe name such as
// 0.3.5-12-gabc1234 and capped at 99. It is 0 for a tag build and for any other suffix, such as
// 0.0.0-ci-abc1234. A release is therefore the lowest code of its patch level, every untagged
// build on top of it has a higher code and installs over it, and the next patch release (+100)
// is higher than all of them. Past 99 commits since the tag, build stays at 99.
// Codes only go up: a release made with the old scheme (major*10000 + minor*100 + patch) has a
// lower code than the same version under this one, so existing installs update normally.
// Tag builds can never carry a suffix: build-release.yml rejects suffixed tags.
val semverRegex = Regex("^v?([0-9]+)[.]([0-9]+)(?:[.]([0-9]+))?")
val strictVersionRegex = Regex("^[0-9]+[.][0-9]+([.][0-9]+)?(-[0-9A-Za-z.-]+)?$")
val describeBuildRegex = Regex("^[0-9]+[.][0-9]+(?:[.][0-9]+)?-([0-9]+)-g[0-9a-f]+$")

fun gitDescribe(): String? = try {
    providers.exec {
        commandLine("git", "describe", "--tags", "--match", "v[0-9]*")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().ifEmpty { null }
} catch (e: Exception) {
    null
}

val ciVersionName: String? = (project.findProperty("CI_VERSION_NAME") as? String)
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
if (ciVersionName != null && !strictVersionRegex.matches(ciVersionName)) {
    throw GradleException("CI_VERSION_NAME '" + ciVersionName + "' must look like MAJOR.MINOR[.PATCH][-suffix]")
}

val resolvedVersionName: String = ciVersionName
    ?: gitDescribe()?.removePrefix("v")
    ?: "0.0.0-dev"

val resolvedVersionCode: Int = run {
    val m = semverRegex.find(resolvedVersionName) ?: return@run 1
    val major = m.groupValues[1].toInt()
    val minor = m.groupValues[2].toInt()
    val patch = m.groupValues[3].ifEmpty { "0" }.toInt()
    if (minor > 99 || patch > 99) {
        throw GradleException("minor and patch must be <= 99 for versionCode scheme: " + resolvedVersionName)
    }
    val build = describeBuildRegex.find(resolvedVersionName)
        ?.groupValues?.get(1)?.toIntOrNull()?.coerceAtMost(99) ?: 0
    (major * 1000000 + minor * 10000 + patch * 100 + build).coerceAtLeast(1)
}

android {
    namespace = "com.tpn.adbautoenable"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tpn.adbautoenable"
        minSdk = 34
        targetSdk = 35

        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("KEYSTORE_FILE") ?: "keystore.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
        getByName("release") {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    testOptions {
        // Worker-thread Log calls are harmless in local JVM tests; NSD/network APIs are explicitly mocked.
        unitTests.isReturnDefaultValues = true
    }
}

 dependencies {
    implementation(libs.nanohttpd)
    implementation(libs.libadb)
    implementation(libs.conscrypt)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.androidx.annotation)
    testImplementation(libs.junit)
    testImplementation(libs.orgjson)
    testImplementation(libs.mockito.core)
}
