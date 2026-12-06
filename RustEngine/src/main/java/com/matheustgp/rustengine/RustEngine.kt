package com.matheustgp.rustengine

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Porta de entrada do motor do Minecraft em Rust (Starling/Horizon), embutido no launcher.
 *
 * O motor é independente do restante do launcher: não usa JVM, LWJGL nem renderizadores. Ele roda em processos próprios
 * (`:rustengine`), então fechar o jogo não derruba o launcher. Só existe uma versão do jogo: [GAME_VERSION].
 */
object RustEngine {
    /** A única versão do Minecraft Java que o motor entende. */
    const val GAME_VERSION = "26.3"

    private const val LIBRARY = "libhorizon_android.so"
    private const val LAUNCHER_ACTIVITY = "io.github.juanluci.starling.LauncherActivity"

    /** Por que o motor não pode ser usado neste aparelho, ou null se pode. */
    fun unsupportedReason(context: Context): String? {
        if (!File(context.applicationInfo.nativeLibraryDir, LIBRARY).isFile) {
            return "A biblioteca do motor (libhorizon_android.so) não está neste build. Rode RustEngine/tools/sync_engine.py"
        }
        val vulkan = context.packageManager.hasSystemFeature("android.hardware.vulkan.version", VULKAN_1_0_3)
        if (!vulkan) return "Este aparelho não tem Vulkan 1.0.3 ou superior"
        return null
    }

    fun isSupported(context: Context): Boolean = unsupportedReason(context) == null

    /**
     * Abre o motor Rust. O Starling confere se a última partida travou, mostra o diagnóstico se for o caso e segue para o
     * jogo; na primeira vez, baixa e prepara os arquivos do Minecraft 26.3 no próprio aparelho.
     */
    fun launch(context: Context) {
        unsupportedReason(context)?.let { throw IllegalStateException(it) }
        context.startActivity(
            Intent().setClassName(context, LAUNCHER_ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /**
     * Faz o Starling usar o Java 25 do launcher em vez de baixar o dele na primeira execução.
     *
     * O preparador (starling_account::java::install) só baixa o JRE se `<filesDir>/preparer/jre25/.starling-runtime` não tiver
     * o SHA-256 do arquivo que ele espera. Aqui copiamos o JRE 25 do launcher para essa pasta e escrevemos esse marcador. O
     * Starling apaga a pasta ao terminar a preparação, por isso é uma CÓPIA (nunca o runtime original do launcher).
     * Os hashes abaixo são os de starling-0.8.0 (crates/starling-account/src/java.rs): atualize ao trocar a versão do motor.
     *
     * Chame fora da thread principal. Devolve false se não deu para aproveitar o Java do launcher; nesse caso o Starling baixa
     * o dele normalmente.
     */
    fun useLauncherJava(context: Context, javaHome: File): Boolean {
        val sha256 = when (Build.SUPPORTED_ABIS.firstOrNull()) {
            "arm64-v8a" -> "d3eb7afe2240c26728a1bb440502c5f18ac3883e932d202dd7f0c9bcbbce4c37"
            "x86_64" -> "7fca862ee1b2d5fe23cd9c9c3d9b7ad3c241947ad1a6cc9464ef2e674867105d"
            else -> return false
        }
        if (!File(javaHome, "lib/libjli.so").isFile) return false
        val target = File(context.filesDir, "preparer/jre25")
        val marker = File(target, ".starling-runtime")
        if (marker.isFile && marker.readText().trim() == sha256) return true
        return try {
            target.deleteRecursively()
            val source = javaHome.toPath()
            Files.walk(source).use { paths ->
                paths.forEach { path ->
                    val destination = target.toPath().resolve(source.relativize(path).toString())
                    if (Files.isDirectory(path)) Files.createDirectories(destination)
                    else Files.copy(path, destination, StandardCopyOption.COPY_ATTRIBUTES)
                }
            }
            marker.writeText(sha256)
            true
        } catch (e: Exception) {
            target.deleteRecursively()
            false
        }
    }

    /** Versões do jogo que o motor próprio (engine/) sabe jogar. */
    val ownEngineVersions = listOf("1.0")

    fun isOwnEngineAvailable(context: Context): Boolean = File(context.applicationInfo.nativeLibraryDir, "libmcrust.so").isFile

    /**
     * Abre o motor próprio em Rust numa versão do jogo. `jar` é o .jar oficial dessa versão no launcher (as texturas vêm dele;
     * sem ele o motor usa cores). O mundo é gerado pelo porte fiel do 1.0.
     */
    fun launchOwnEngine(context: Context, version: String, jar: File?, seed: Long? = null, assets: File? = null, assetIndex: String? = null) {
        check(isOwnEngineAvailable(context)) { "libmcrust.so não está neste build. Rode engine: cargo ndk ... build" }
        context.startActivity(
            Intent(context, McRustActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(McRustActivity.EXTRA_VERSION, version)
                .putExtra(McRustActivity.EXTRA_JAR, jar?.takeIf { it.isFile }?.absolutePath ?: "")
                .putExtra(McRustActivity.EXTRA_SEED, seed?.toString() ?: "")
                .putExtra(McRustActivity.EXTRA_ASSETS, assets?.takeIf { it.isDirectory }?.absolutePath ?: "")
                .putExtra(McRustActivity.EXTRA_ASSET_INDEX, assetIndex ?: "")
        )
    }

    /**
     * Baixa o `client.jar` oficial de `version` (dos servidores da Mojang, conferindo o SHA-1) para `dest` se ele ainda não existe.
     * O motor próprio só usa o jar para as texturas e a interface; o jogador não precisa instalar a versão no launcher.
     * Chame fora da thread principal. Devolve true se o arquivo está em `dest` ao final.
     */
    fun ensureGameJar(version: String, dest: File): Boolean {
        if (dest.isFile) return true
        return try {
            fun fetch(url: String) = java.net.URL(url).openStream().use { it.readBytes() }
            val manifest = org.json.JSONObject(String(fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")))
            val versions = manifest.getJSONArray("versions")
            var versionUrl: String? = null
            for (i in 0 until versions.length()) {
                val v = versions.getJSONObject(i)
                if (v.getString("id") == version) versionUrl = v.getString("url")
            }
            val client = org.json.JSONObject(String(fetch(versionUrl ?: return false))).getJSONObject("downloads").getJSONObject("client")
            val bytes = fetch(client.getString("url"))
            val sha1 = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
            if (sha1 != client.getString("sha1")) return false
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".part")
            tmp.writeBytes(bytes)
            tmp.renameTo(dest)
        } catch (e: Exception) {
            false
        }
    }

    /** Onde o launcher guarda os arquivos oficiais do Minecraft (mesmo layout do launcher oficial). */
    class GameFiles(val versionsHome: File, val librariesHome: File, val assetsHome: File)

    /**
     * Aproveita o Minecraft 26.3 que o launcher já baixou, em vez de o Starling baixar tudo de novo.
     *
     * Copia o JSON e o jar da versão, as bibliotecas e os assets que o JSON cita para `<filesDir>/minecraft`, a pasta que o
     * Starling usa (accounts::files_root). Nada é marcado como "completo": quando o jogador pede o download, o Starling confere
     * o SHA-1 de cada arquivo (starling_account::files::download) e só baixa o que falta ou não bate, como o jar do servidor.
     * Por isso é seguro copiar: um arquivo diferente do esperado simplesmente é baixado de novo.
     *
     * Chame fora da thread principal. Devolve quantos arquivos foram copiados, ou -1 se a 26.3 não está no launcher.
     */
    fun useLauncherGameFiles(context: Context, files: GameFiles): Int {
        val id = GAME_VERSION
        val sourceJson = File(files.versionsHome, "$id/$id.json")
        if (!sourceJson.isFile) return -1
        val root = File(context.filesDir, "minecraft")
        var copied = 0

        fun copy(from: File, to: File) {
            if (!from.isFile) return
            if (to.isFile && to.length() == from.length()) return // o Starling confere o hash depois
            to.parentFile?.mkdirs()
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
            copied++
        }

        return try {
            val version = org.json.JSONObject(sourceJson.readText())
            copy(sourceJson, File(root, "versions/$id/$id.json"))
            copy(File(files.versionsHome, "$id/$id.jar"), File(root, "versions/$id/$id.jar"))

            val libraries = version.optJSONArray("libraries")
            for (i in 0 until (libraries?.length() ?: 0)) {
                val path = libraries!!.getJSONObject(i).optJSONObject("downloads")?.optJSONObject("artifact")?.optString("path")
                if (!path.isNullOrEmpty()) copy(File(files.librariesHome, path), File(root, "libraries/$path"))
            }

            val assetId = version.optJSONObject("assetIndex")?.optString("id")
            if (!assetId.isNullOrEmpty()) {
                val indexFile = File(files.assetsHome, "indexes/$assetId.json")
                if (indexFile.isFile) {
                    copy(indexFile, File(root, "assets/indexes/$assetId.json"))
                    val objects = org.json.JSONObject(indexFile.readText()).optJSONObject("objects")
                    objects?.keys()?.forEach { name ->
                        val hash = objects.getJSONObject(name).optString("hash")
                        if (hash.length > 2) {
                            val rel = "objects/${hash.substring(0, 2)}/$hash"
                            copy(File(files.assetsHome, rel), File(root, "assets/$rel"))
                        }
                    }
                }
            }
            copied
        } catch (e: Exception) {
            -1
        }
    }

    // 0x400003 = Vulkan 1.0.3, o mesmo requisito do manifesto do Starling
    private const val VULKAN_1_0_3 = 0x400003
}
