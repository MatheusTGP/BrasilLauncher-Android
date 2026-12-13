import java.util.Properties

import com.android.build.api.variant.FilterConfiguration.FilterType.ABI
import com.android.build.gradle.tasks.MergeSourceSetFolders
import com.github.megatronking.stringfog.plugin.StringFogExtension

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android") version "2.4.21"
    // Gera o índice do EventBus na compilação (sem ele, cada tela procurava os @Subscribe por reflexão ao abrir)
    id("org.jetbrains.kotlin.kapt") version "2.4.21"
    id("stringfog")
}
apply(plugin = "stringfog")

val getCFApiKey = {
    // A chave do CurseForge NUNCA vai para o repositório: vem do segredo do CI ou de um arquivo local ignorado pelo
    // git (curseforge_key.txt na raiz, ou curseforge.key= no local.properties). Segredo ausente no GitHub Actions
    // chega como variável VAZIA (não nula), por isso o teste de vazio.
    val fromEnv = System.getenv("CURSEFORGE_API_KEY")?.trim()?.takeIf { it.isNotEmpty() }
    val fromFile = File(rootDir, "curseforge_key.txt").takeIf { it.canRead() && it.isFile }
        ?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    val fromLocalProperties = File(rootDir, "local.properties").takeIf { it.canRead() && it.isFile }?.let { file ->
        Properties().apply { file.inputStream().use { load(it) } }.getProperty("curseforge.key")?.trim()?.takeIf { it.isNotEmpty() }
    }
    fromEnv ?: fromFile ?: fromLocalProperties ?: run {
        logger.warn("BUILD: no CurseForge key (CURSEFORGE_API_KEY, curseforge_key.txt or local.properties curseforge.key): CurseForge will be disabled")
        ""
    }
}

val getBuildType = {
    val buildType = System.getenv("ZL_BUILD_TYPE") ?: "DEBUG"
    logger.warn("BUILD: Build Type --> $buildType")
    buildType
}

val nameId = project.findProperty("launcher_package") as? String ?: error("The \"launcher_package\" property is not set in gradle.properties.")
val generatedBrandDir = file("$buildDir/generated/source/brasil/java")
val launcherAPPName = project.findProperty("launcher_app_name") as? String ?: error("The \"launcher_app_name\" property is not set in gradle.properties.")
val launcherName = project.findProperty("launcher_name") as? String ?: error("The \"launcher_name\" property is not set in gradle.properties.")
val launcherVersionCode = (project.findProperty("launcher_version_code") as? String)?.toIntOrNull() ?: error("The \"launcher_version_code\" property is not set as an integer in gradle.properties.")
val launcherVersionName = project.findProperty("launcher_version_name") as? String ?: error("The \"launcher_version_name\" property is not set in gradle.properties.")

configurations {
    create("instrumentedClasspath") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
}

configure<StringFogExtension> {
    implementation = "com.github.megatronking.stringfog.xor.StringFogImpl"
    fogPackages = arrayOf(nameId)
    kg = com.github.megatronking.stringfog.plugin.kg.RandomKeyGenerator()
    mode = com.github.megatronking.stringfog.plugin.StringFogMode.bytes
}

android {
    namespace = nameId
    compileSdk = 36

    signingConfigs {
        create("releaseBuild") {
            // Chave oficial do BrasilLauncher, nesta ordem:
            //  1) keystore.properties na raiz do projeto (fora do git): storeFile, storePassword, keyAlias, keyPassword;
            //  2) variáveis de ambiente do CI: BRASIL_KEYSTORE_FILE, BRASIL_KEYSTORE_PASSWORD, BRASIL_KEY_ALIAS, BRASIL_KEY_PASSWORD;
            //  3) sem nenhuma das duas (quem compila por conta própria): assina com a chave de debug. O APK instala e roda,
            //     mas NÃO é o APK oficial e não atualiza por cima dele (a assinatura é outra).
            val props = Properties()
            rootProject.file("keystore.properties").takeIf { it.isFile }?.inputStream()?.use { props.load(it) }
            val envStore = System.getenv("BRASIL_KEYSTORE_FILE")
            when {
                props.getProperty("storeFile") != null -> {
                    storeFile = rootProject.file(props.getProperty("storeFile")).takeIf { it.isFile } ?: file(props.getProperty("storeFile"))
                    storePassword = props.getProperty("storePassword")
                    keyAlias = props.getProperty("keyAlias")
                    keyPassword = props.getProperty("keyPassword")
                }
                envStore != null -> {
                    storeFile = file(envStore)
                    storePassword = System.getenv("BRASIL_KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("BRASIL_KEY_ALIAS")
                    keyPassword = System.getenv("BRASIL_KEY_PASSWORD")
                }
                else -> {
                    storeFile = file("debug.keystore")
                    storePassword = "android"
                    keyAlias = "androiddebugkey"
                    keyPassword = "android"
                }
            }
        }
        create("customDebug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    defaultConfig {
        applicationId = nameId
        minSdk = 26
        targetSdk = 34
        versionCode = launcherVersionCode
        versionName = launcherVersionName
        multiDexEnabled = true //important
        manifestPlaceholders["launcher_name"] = launcherAPPName
    }

    buildTypes {
        val storageProviderId = "$nameId.storage_provider"

        getByName("debug") {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("customDebug")
            resValue("string", "storageProviderAuthorities", "$storageProviderId.debug")
        }
        create("proguard") {
            initWith(getByName("debug"))
            isMinifyEnabled = true
            isShrinkResources = true
            matchingFallbacks.addAll(listOf("release", "debug"))
        }
        create("proguardNoDebug") {
            initWith(getByName("proguard"))
            isDebuggable = false
            matchingFallbacks.addAll(listOf("release", "debug"))
        }
        getByName("release") {
            // Sem R8: nem ofuscação, nem redução de código ou recursos. O launcher usa reflexão, JNI e Gson em muitos pontos, então
            // o release fica igual ao debug em comportamento (o APK só fica um pouco maior).
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            resValue("string", "storageProviderAuthorities", storageProviderId)
            signingConfig = signingConfigs.getByName("releaseBuild")
        }
    }

    sourceSets["main"].java.srcDirs(generatedBrandDir)

    androidComponents {
        onVariants { variant ->
            variant.outputs.forEach { output ->
                if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                    val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
                    afterEvaluate {
                        val task = tasks.named("merge${variantName}Assets").get() as MergeSourceSetFolders
                        // Ensure LWJGL modules are built before merging assets
                        task.dependsOn(":jre_lwjgl3glfw:jar")
                        // A arquitetura decide quais Javas ficam: sem declarar como entrada, trocar de -Darch sem limpar o build
                        // reaproveitava a pasta anterior e o APK saía com o Java da outra arquitetura
                        val arch: String = System.getProperty("arch", "all")
                        task.inputs.property("arch", arch)
                        task.doLast {
                            val assetsDir = task.outputDir.get().asFile
                            val jreList = listOf("jre-8", "jre-17", "jre-21", "jre-25")
                            println("arch:$arch")
                            jreList.forEach { jreVersion ->
                                val runtimeDir = File("$assetsDir/components/$jreVersion")
                                println("runtimeDir:${runtimeDir.absolutePath}")
                                runtimeDir.listFiles()?.forEach {
                                    if (arch != "all" && it.name != "version" && !it.name.contains("universal") && it.name != "bin-${arch}.tar.xz") {
                                        println("delete:${it} : ${it.delete()}")
                                    }
                                }
                            }
                        }
                    }

                    (output.getFilter(ABI)?.identifier ?: "all").let { abi ->
                        val baseName = "$launcherName-${if (variant.buildType == "release") defaultConfig.versionName else "Debug-${defaultConfig.versionName}"}"
                        output.outputFileName = if (abi == "all") "$baseName.apk" else "$baseName-$abi.apk"
                    }
                }
            }
        }
    }

    splits {
        val arch = System.getProperty("arch", "all")
        if (arch != "all") {
            abi {
                isEnable = true
                reset()
                when (arch) {
                    "arm" -> include("armeabi-v7a")
                    "arm64" -> include("arm64-v8a")
                    "x86" -> include("x86")
                    "x86_64" -> include("x86_64")
                }
            }
        }
    }

    ndkVersion = "27.3.13750724"

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/jni/Android.mk")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/libbytehook.so")
        }
    }

    buildFeatures {
        prefab = true
        buildConfig = true
        viewBinding = true
    }

    buildToolsVersion = "34.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

fun generateJavaClass(sourceOutputDir: File, packageName: String, className: String, constantMap: Map<String, String>) {
    val outputDir = File(sourceOutputDir, packageName.replace(".", "/"))
    outputDir.mkdirs()
    val javaFile = File(outputDir, "$className.java")
    val constants = constantMap.entries.joinToString("\n") { (key, value) ->
        "\tpublic static final String $key = \"$value\";"
    }
    javaFile.writeText(
        """
        |/**
        | * Automatically generated file. DO NOT MODIFY
        | */
        |package $packageName;
        |
        |public class $className {
        |$constants
        |}
        """.trimMargin()
    )
    println("Generated Java file: ${javaFile.absolutePath}")
}

tasks.register("generateInfoDistributor") {
    description = "Info Distributor"
    doLast {
        val constantMap = mapOf(
            "CURSEFORGE_API_KEY" to getCFApiKey(),
            "LAUNCHER_NAME" to project.property("launcher_name").toString(),
            "APP_NAME" to project.property("launcher_app_name").toString(),
            "BUILD_TYPE" to getBuildType()
        )
        generateJavaClass(generatedBrandDir, nameId, "InfoDistributor", constantMap)
    }
}

tasks.named("preBuild") {
    dependsOn("generateInfoDistributor")
}

kapt {
    arguments {
        arg("eventBusIndex", "com.matheustgp.brasillauncher.BrasilEventBusIndex")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.navigation:navigation-fragment-ktx:2.10.2")
    // Player de música (com.matheustgp.brasillauncher.media): ExoPlayer + sessão/notificação do Media3
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("javax.annotation:javax.annotation-api:1.3.2")
    implementation("commons-codec:commons-codec:1.23.0")
    // implementation("com.wu-man:android-bsf-api:3.1.3")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.annotation:annotation:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.palette:palette-ktx:1.1.0")
    implementation("androidx.navigation:navigation-ui-ktx:2.10.2")

    implementation("com.github.duanhong169:checkerboarddrawable:1.0.2")
    implementation("com.github.PojavLauncherTeam:portrait-sdp:ed33e89cbc")
    implementation("com.github.PojavLauncherTeam:portrait-ssp:6c02fd739b")
    implementation("com.github.Mathias-Boulay:ExtendedView:1.0.0")
    implementation("com.github.Mathias-Boulay:android_gamepad_remapper:2.0.3")
    implementation("com.github.Mathias-Boulay:virtual-joystick-android:1.14")
    implementation("com.github.skydoves:powerspinner:1.2.7")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.github.angcyo.DslTablayout:TabLayout:3.6.5")

    implementation("com.github.megatronking.stringfog:xor:5.0.0")

    implementation("top.fifthlight.touchcontroller:proxy-client-android:0.0.2")

    // implementation("com.intuit.sdp:sdp-android:1.0.5")
    // implementation("com.intuit.ssp:ssp-android:1.0.5")

    implementation("org.tukaani:xz:1.12")
    // Importar uma .minecraft em .rar (só RAR4; o RAR5 não tem leitor em Java e pede para converter)
    implementation("com.github.junrar:junrar:7.5.5")
    // Our version of exp4j can be built from source at
    // https://github.com/PojavLauncherTeam/exp4j
    implementation("net.sourceforge.htmlcleaner:htmlcleaner:2.29")
    implementation("com.bytedance:bytehook:1.0.10")

    // Tudo sobre mundos (level.dat, lista de mundos, mapa): módulo próprio, sem depender do app
    implementation(project(":WorldManager"))
    // Texturas (ver resource packs em 2D e 3D), Skin Studio (criar skins) e o visualizador 3D que os dois usam: módulos
    // independentes entre si; só o app liga um ao outro (o MeshViewer não sabe o que é pack nem skin)
    implementation(project(":TextureViewer"))
    implementation(project(":SkinStudio"))
    implementation(project(":MeshViewer"))
    implementation(project(":RustEngine"))

    // implementation("net.sourceforge.streamsupport:streamsupport-cfuture:1.7.0")

    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))

    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("com.google.android.flexbox:flexbox:3.0.0")
    implementation("io.github.petterpx:floatingx:2.3.7")
    implementation("org.greenrobot:eventbus:3.3.1")
    kapt("org.greenrobot:eventbus-annotation-processor:3.3.1")
    implementation("com.moandjiezana.toml:toml4j:0.7.2") {
        exclude(group = "com.google.code.gson", module = "gson")
    }
}

// O lint lê as assets que os jars de jre_lwjgl3glfw geram: declara a dependência (o Gradle exige).
// Inclui o modelo do lint (generate*LintReportModel / generate*LintModel), usado pelo lintDebug.
tasks.matching {
    it.name.contains("LintVital", ignoreCase = true) || it.name.startsWith("lintAnalyze") ||
        it.name.contains("LintReportModel") || it.name.contains("LintModel")
}.configureEach {
    dependsOn(":jre_lwjgl3glfw:lwjgl-3.3.3:jar", ":jre_lwjgl3glfw:lwjgl-3.4.1:jar")
}
