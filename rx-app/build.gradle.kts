// rx-appï¼šReX çš„ App å±¤ï¼ˆRepo ç‹€æ…‹ï¼‹å…¨éƒ¨ç•«é¢ï¼‰ï¼ŒAndroid èˆ‡ iOS å…±ç”¨ï¼ˆCompose Multiplatformï¼‰ã€‚
// å¹³å°å·®ç•°åœ¨ Platform ä»‹é¢ï¼šAndroid å¯¦ä½œåœ¨ app æ¨¡çµ„ï¼ŒiOS å¯¦ä½œåœ¨ iosMainï¼ˆrx-ios æ‰“åŒ…æˆ iOS Appï¼‰ã€‚
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

// Mac ä¸Šåªå»º iOS æ™‚ä¸éœ€è¦ Android SDKï¼š-Prx.iosOnly=true å°±ä¸å¥— Android å¤–æŽ›
val iosOnly = providers.gradleProperty("rx.iosOnly").isPresent
if (!iosOnly) apply(plugin = "com.android.library")

// å­—ä¸²è¡¨ï¼šå”¯ä¸€æ­£æœ¬æ˜¯ app/src/main/res/values*/strings.xmlï¼ˆAndroid æ¸…å–®ï¼é€šçŸ¥ä¹Ÿç”¨å®ƒï¼‰ã€‚
// é€™è£¡åœ¨å»ºç½®æ™‚è½‰æˆ Kotlin è¡¨ï¼ŒiOS èˆ‡å…±ç”¨ç•«é¢ç”¨åŒä¸€ä»½ï¼›èªžè¨€ç”± App è‡ªå·±ä¾ç³»çµ±åå¥½æŒ‘ï¼ˆç¹ï¼ç°¡è¦çœ‹æ–‡å­—ç³»çµ±ï¼Œä¸åªçœ‹åœ°å€ï¼‰ã€‚
val stringsSrc = rootDir.resolve("app/src/main/res")
val stringsOut = layout.buildDirectory.dir("generated/rxstrings/commonMain/kotlin")
val genStrings by tasks.registering {
    inputs.dir(stringsSrc)
    outputs.dir(stringsOut)
    doLast {
        fun load(dir: String): Map<String, String> {
            val f = stringsSrc.resolve("$dir/strings.xml")
            if (!f.exists()) return emptyMap()
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
            val nodes = doc.getElementsByTagName("string")
            return (0 until nodes.length).associate { i ->
                val e = nodes.item(i) as org.w3c.dom.Element
                var t = e.textContent
                if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) t = t.substring(1, t.length - 1)
                t = t.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n").replace("\\t", "\t").replace("\\@", "@").replace("\\?", "?")
                e.getAttribute("name") to t
            }
        }
        val en = load("values")
        val langs = linkedMapOf("en" to en, "vi" to load("values-vi"), "zhHant" to load("values-b+zh+Hant"), "zhHans" to load("values-b+zh+Hans"), "ja" to load("values-ja"))
        val keys = en.keys.sorted()
        fun lit(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t").replace("$", "\\$") + "\""
        val sb = StringBuilder()
        sb.append("// è‡ªå‹•ç”¢ç”Ÿï¼ˆrx-app genStringsï¼‰ï¼Œä¸è¦æ‰‹æ”¹ã€‚ä¾†æºï¼šapp/src/main/res/values*/strings.xml\n")
        sb.append("package io.github.xeno_hf.rex.res\n\n")
        sb.append("object R {\n    object string {\n")
        keys.forEachIndexed { i, k -> sb.append("        const val $k = $i\n") }
        sb.append("    }\n}\n\n")
        sb.append("internal object StringTables {\n")
        langs.forEach { (lang, m) ->
            sb.append("    val $lang: Array<String?> = arrayOf(\n")
            keys.forEach { k -> sb.append("        ").append(m[k]?.let(::lit) ?: "null").append(",\n") }
            sb.append("    )\n")
        }
        sb.append("}\n")
        val out = stringsOut.get().asFile.resolve("io/github/xeno_hf/rex/res/R.kt")
        out.parentFile.mkdirs()
        out.writeText(sb.toString())
    }
}

kotlin {
    if (!iosOnly) androidTarget {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    // iOS: RexKit.framework for Swift entry point
    listOf(iosArm64()).forEach {
        it.binaries.framework {
            baseName = "RexKit"
            isStatic = false
            freeCompilerArgs += "-Xbinary=bundleId=io.github.xeno_hf.rex.shared"
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(genStrings)
            kotlin.srcDir(rootDir.resolve("xb-calui/src/commonMain/kotlin"))
            dependencies {
                api(project(":rx-session"))
                api(project(":xb-link"))
                api(compose.runtime)
                api(compose.foundation)
                api(compose.material3)
                api(compose.ui)
                implementation(compose.components.resources)
                implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
            }
        }
        if (!iosOnly) androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.10.1")
            implementation("androidx.core:core-ktx:1.15.0")
        }
    }
}

if (!iosOnly) extensions.configure<com.android.build.gradle.LibraryExtension>("android") {
    namespace = "io.github.xeno_hf.rex.shared"
    compileSdk = 35
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

compose.resources {
    publicResClass = false
    packageOfResClass = "io.github.xeno_hf.rex.res"
    generateResClass = always
}

