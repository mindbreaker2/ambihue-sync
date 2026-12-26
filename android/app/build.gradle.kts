plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.doc_clemens.ambihue"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.doc_clemens.ambihue"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("VERSION_CODE") ?: "10003").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "0.8.4-homekit"
    }

    signingConfigs {
        create("release") {
            // CI provides a keystore via secrets; local builds fall back to the debug key.
            val ks = System.getenv("SIGNING_KEYSTORE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                storeType = "pkcs12"
            } else {
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    sourceSets["main"].java.srcDir("../vendor/hap-java/java")
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // multicast on the loopback interface needs an IPv4 socket on macOS
        unitTests.all { it.systemProperty("java.net.preferIPv4Stack", "true") }
    }
    packaging {
        resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/io.netty.versions.properties")
    }
}

dependencies {
    implementation("io.netty:netty-codec-http:4.1.142.Final")
    implementation("io.netty:netty-handler:4.1.142.Final")
    implementation("com.nimbusds:srp6a:1.5.2")
    implementation("net.vrallev.ecc:ecc-25519-java:1.0.1")
    implementation("org.glassfish:javax.json:1.0.4")
    implementation("org.jmdns:jmdns:3.5.6")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.bouncycastle:bctls-jdk18on:1.78.1")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    testImplementation("junit:junit:4.13.2")
}
