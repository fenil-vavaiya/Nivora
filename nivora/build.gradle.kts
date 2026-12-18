plugins {
    alias(libs.plugins.android.library)
    id("maven-publish")
}

android {
    namespace = "com.roviora.nivora"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Lower than your apps on purpose: an app's minSdk can't be below the library's.
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {
    // "api", because apps use AdView, NativeAd and the consent classes directly
    api(libs.ads.mobile.sdk)
    api(libs.user.messaging.platform)
    implementation(libs.androidx.lifecycle.process)

    // Meta mediation, for every app. The old ads SDK must never come in with it.
    implementation(libs.ads.mediation.facebook) {
        exclude(group = "com.google.android.gms", module = "play-services-ads")
        exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
    }
}

publishing {
    publications {
        register<MavenPublication>("release") {
            // JitPack sets GROUP and VERSION (your Git tag). On your own PC the fallbacks are used.
            groupId = System.getenv("GROUP") ?: "com.roviora"
            artifactId = "nivora"
            version = System.getenv("VERSION") ?: "local"

            afterEvaluate {
                from(components["release"])
            }
        }
    }
}
