import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// sherpa-onnx (Apache-2.0) runs the Piper voice on the phone. Its AAR is only on GitHub releases (no Maven), so the
// build downloads it once into app/libs (git-ignored) and checks its SHA-256. 1.13.x is the last line whose Android
// build still includes the espeak-ng phonemizer that Piper voices need (docs/VOICE.md).
val sherpaVersion = "1.13.8"
val sherpaSha256 = "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96"
val sherpaAar = file("libs/sherpa-onnx-$sherpaVersion.aar")
fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
if (!sherpaAar.exists() || sha256(sherpaAar) != sherpaSha256) {
    sherpaAar.parentFile.mkdirs()
    val tmp = File(sherpaAar.path + ".part")
    URI("https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar")
        .toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
    check(sha256(tmp) == sherpaSha256) { "sherpa-onnx AAR checksum mismatch" }
    tmp.renameTo(sherpaAar)
}

// tiny-ava runs on onnxruntime-android 1.28.0. sherpa-onnx 1.13.8 bundles its own ONNX Runtime 1.28.2, whose C API
// (version 28, the same) is tagged VERS_1.28.2 instead of VERS_1.28.0, so the two cannot share one libonnxruntime.so.
// The AAR used by the build is the pinned one with its ONNX Runtime left out and its JNI library asking for
// OrtGetApiBase@VERS_1.28.0 (the only ONNX Runtime symbol it imports): one runtime, the official build, for both voices.
val sherpaForOrt = file("libs/sherpa-onnx-$sherpaVersion-ort-1.28.0.aar")
if (!sherpaForOrt.exists()) {
    val tmp = File(sherpaForOrt.path + ".part")
    ZipFile(sherpaAar).use { zin ->
        ZipOutputStream(tmp.outputStream()).use { zout ->
            for (e in zin.entries()) {
                if (e.name.endsWith("/libonnxruntime.so")) continue
                var bytes = zin.getInputStream(e).readBytes()
                if (e.name.endsWith("/libsherpa-onnx-jni.so")) bytes = renameNeededVersion(bytes, "VERS_1.28.2", "VERS_1.28.0")
                zout.putNextEntry(ZipEntry(e.name).apply { time = e.time })
                zout.write(bytes)
                zout.closeEntry()
            }
        }
    }
    tmp.renameTo(sherpaForOrt)
}

/** An ELF library with its needed symbol version [from] renamed to [to] (same length), hash included. */
fun renameNeededVersion(elf: ByteArray, from: String, to: String): ByteArray {
    require(from.length == to.length)
    val b = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
    val is64 = elf[4].toInt() == 2
    val shoff = if (is64) b.getLong(0x28).toInt() else b.getInt(0x20)
    val (shentsize, shnum) = if (is64) b.getShort(0x3A).toInt() to b.getShort(0x3C).toInt() else b.getShort(0x2E).toInt() to b.getShort(0x30).toInt()
    fun section(i: Int): Triple<Int, Int, Int> { // type, offset, link
        val at = shoff + i * shentsize
        return if (is64) Triple(b.getInt(at + 4), b.getLong(at + 0x18).toInt(), b.getInt(at + 0x28))
        else Triple(b.getInt(at + 4), b.getInt(at + 0x10), b.getInt(at + 0x18))
    }
    val verneed = (0 until shnum).map(::section).single { it.first == 0x6ffffffe } // SHT_GNU_verneed
    val strtab = section(verneed.third).second
    fun elfHash(s: String): Int { var h = 0L; for (c in s) { h = (h shl 4) + c.code; val g = h and 0xf0000000L; if (g != 0L) h = h xor (g ushr 24); h = h and g.inv() }; return h.toInt() }
    var found = 0
    var vn = verneed.second
    while (true) {
        var aux = vn + b.getInt(vn + 8)
        repeat(b.getShort(vn + 2).toInt()) {
            val name = strtab + b.getInt(aux + 8)
            if (String(elf, name, from.length + 1, Charsets.US_ASCII) == from + "\u0000") {
                to.toByteArray(Charsets.US_ASCII).copyInto(elf, name)
                b.putInt(aux, elfHash(to)); found++
            }
            aux += b.getInt(aux + 12)
        }
        val next = b.getInt(vn + 12)
        if (next == 0) break
        vn += next
    }
    check(found > 0) { "symbol version $from not found" }
    return elf
}

// Release signing comes from keystore.properties (git-ignored; the release workflow writes it from secrets).
val keystoreProps = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

android {
    namespace = "io.github.amirabbasjadidi.dabir"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.amirabbasjadidi.dabir"
        minSdk = 26
        targetSdk = 37
        // The release workflow passes both from the git tag (v1.2.3 -> 1.2.3 / 10203).
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Phones (64- and 32-bit ARM) and the x86_64 emulator; 32-bit x86 is left out to keep the APK smaller.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    packaging {
        // Only the JNI library and ONNX Runtime are used; the C and C++ API libraries are not.
        jniLibs.excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }

    signingConfigs {
        if (keystoreProps != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The mock AI server and in-memory stores are used by JVM tests and emulator tests alike.
    sourceSets {
        getByName("test").kotlin.directories += "src/sharedTest/java"
        getByName("androidTest").kotlin.directories += "src/sharedTest/java"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.room.runtime)
    implementation(libs.okhttp)
    implementation(libs.onnxruntime.android)
    implementation(files(sherpaForOrt))
    ksp(libs.room.compiler)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.mockwebserver)
    androidTestImplementation(libs.test.ext.junit)
}
