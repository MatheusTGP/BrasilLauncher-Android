package com.matheustgp.brasillauncher.feature.version

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.VersionInfo
import net.kdt.pojavlaunch.Tools
import java.io.File

class VersionInfoUtils {
    companion object {
        private const val VERSION_PATTERN = """(\d+\.\d+(?:\.\d+)?|\d{2}w\d{2}[a-z])"""

        // "1.20.4-OptiFine_HD_U_I7_pre3"       -> 1.20.4
        // "1.21.3-OptiFine_HD_U_J2_pre6"       -> 1.21.3
        private val OPTIFINE_ID_REGEX = """$VERSION_PATTERN-OptiFine""".toRegex()
        // "1.20.2-forge-48.1.0"                -> 1.20.2
        // "1.21.3-forge-53.0.23"               -> 1.21.3
        private val FORGE_REGEX = """$VERSION_PATTERN-forge""".toRegex()
        // "1.7.10-Forge10.13.4.1614-1.7.10"    -> 1.7.10
        private val FORGE_OLD_REGEX = """^$VERSION_PATTERN-Forge""".toRegex()
        // "fabric-loader-0.15.7-1.20.4"        -> 1.20.4
        // "fabric-loader-0.16.9-1.21.3"        -> 1.21.3
        private val FABRIC_REGEX = """fabric-loader-[\w.-]+-$VERSION_PATTERN""".toRegex()
        // "quilt-loader-0.23.1-1.20.4"         -> 1.20.4
        // "quilt-loader-0.27.1-beta.1-1.21.3"  -> 1.21.3
        private val QUILT_REGEX = """quilt-loader-[\w.-]+-$VERSION_PATTERN""".toRegex()

        private val LOADER_DETECTORS = listOf<(String) -> String?>(
            { id ->
                OPTIFINE_ID_REGEX.find(id)?.groupValues?.get(1)
            },
            { id ->
                FORGE_REGEX.find(id)?.groupValues?.get(1)
            },
            { id ->
                FORGE_OLD_REGEX.find(id)?.groupValues?.get(1)
            },
            { id ->
                FABRIC_REGEX.find(id)?.groupValues?.get(1)
            },
            { id ->
                QUILT_REGEX.find(id)?.groupValues?.get(1)
            }
        )

        fun parseJson(jsonFile: File): VersionInfo? {
            return runCatching {
                val json = Tools.read(jsonFile)
                val jsonObject = JsonParser.parseString(json).asJsonObject
                val (versionId, loaderInfo) = detectMinecraftAndLoader(jsonObject)
                VersionInfo(versionId, loaderInfo.takeIf { it.isNotEmpty() }?.toTypedArray())
            }.getOrElse {
                Logging.e("VersionInfoUtils", "Error parsing version json", it)
                null
            }
        }

        private fun detectMinecraftAndLoader(versionJson: JsonObject): Pair<String, List<VersionInfo.LoaderInfo>> {
            val mcVersion = extractMinecraftVersion(versionJson).also {
                Logging.i("VersionInfoUtils", "Detected Minecraft version: $it")
            }
            val loaderInfo = detectModLoaders(versionJson).also {
                Logging.i("VersionInfoUtils", "Detected ModLoader: $it")
            }
            return mcVersion to loaderInfo
        }

        private fun extractMinecraftVersion(json: JsonObject): String {
            // versão instalada pelo HMCL
            if (json.has("patches") && json.get("patches").isJsonArray) {
                val patches = json.getAsJsonArray("patches")
                if (patches.size() > 0) {
                    val minecraft = patches[0].asJsonObject
                    if (minecraft.has("version")) {
                        return minecraft.get("version").asString
                    }
                }
            }

            // pelas bibliotecas do minecraft
            json.getAsJsonArray("libraries")?.forEach { lib ->
                val (group, artifact, version) = lib.asJsonObject["name"].asString.split(":").let {
                    Triple(it[0], it[1], it.getOrNull(2) ?: "")
                }
                if (group == "net.minecraft" && (artifact == "client" || artifact == "server")) {
                    return version
                }
            }

            // Instância criada pelo LabyModSource: traz a versão do Minecraft num campo próprio
            json.get("_minecraftVersion")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }?.let { return it }

            val id = json["id"].asString
            return if (json.has("inheritsFrom")) json["inheritsFrom"].asString
            // pelo ID da versão
            else LOADER_DETECTORS.firstNotNullOfOrNull { it(id) } ?: id
        }

        /**
         * Todos os loaders da versão, na ordem das bibliotecas. Antes parava no primeiro: Forge + OptiFine (ou o
         * contrário) ficava só com um deles, e a tela de mods filtrava/avisava pelo loader errado.
         */
        private fun detectModLoaders(versionJson: JsonObject): List<VersionInfo.LoaderInfo> {
            // LabyMod 3: o jar do cliente é o do LabyMod; o LabyModSource marca o JSON com a versão
            versionJson.get("_labymod")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                ?.let { return listOf(VersionInfo.LoaderInfo("LabyMod", it)) }

            val found = LinkedHashMap<String, VersionInfo.LoaderInfo>()
            fun add(info: VersionInfo.LoaderInfo) { found.putIfAbsent(info.name, info) }

            versionJson.getAsJsonArray("libraries")?.forEach { libElement ->
                val lib = libElement.asJsonObject
                val (group, artifact, version) = lib.get("name").asString.split(":").let {
                    Triple(it[0], it[1], it.getOrNull(2) ?: "")
                }

                when {
                    //Fabric
                    group == "net.fabricmc" && artifact == "fabric-loader" ->
                        add(VersionInfo.LoaderInfo("Fabric", version))

                    //Forge
                    group == "net.minecraftforge" && (artifact == "forge" || artifact == "fmlloader") -> {
                        val forgeVersion = when {
                            // Novo:   1.21.4-54.0.26                 -> 54.0.26
                            version.count { it == '-' } == 1 -> version.substringAfterLast('-')
                            // Antigo: 1.7.10-10.13.4.1614-1.7.10     -> 10.13.4.1614
                            version.count { it == '-' } >= 2 -> version.split("-").let { parts ->
                                when {
                                    parts.size >= 3 && parts[0] == parts.last() -> parts[1]
                                    else -> version
                                }
                            }
                            else -> version
                        }
                        add(VersionInfo.LoaderInfo("Forge", forgeVersion))
                    }

                    //NeoForge
                    group == "net.neoforged.fancymodloader" && artifact == "loader" -> {
                        val neoVersion = versionJson.getAsJsonObject("arguments")
                            ?.getAsJsonArray("game")
                            ?.findNeoForgeVersion()
                            ?: version
                        add(VersionInfo.LoaderInfo("NeoForge", neoVersion))
                    }

                    //OptiFine
                    (group == "optifine" || group == "net.optifine") && artifact == "OptiFine" ->
                        add(VersionInfo.LoaderInfo("OptiFine", version))

                    //Quilt
                    group == "org.quiltmc" && artifact == "quilt-loader" ->
                        add(VersionInfo.LoaderInfo("Quilt", version))

                    //LiteLoader
                    group == "com.mumfrey" && artifact == "liteloader" ->
                        add(VersionInfo.LoaderInfo("LiteLoader", version))
                }
            }

            return found.values.toList()
        }

        /** O NeoForge guarda a versão nos argumentos do jogo (arguments.game). */
        private fun JsonArray.findNeoForgeVersion(): String? {
            val args = this.mapNotNull { it.takeIf(JsonElement::isJsonPrimitive)?.asString }
            return args.zipWithNext().find { it.first == "--fml.neoForgeVersion" }?.second
        }
    }
}