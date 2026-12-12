/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
 * Copyright (C) 2026  MatheusTGP
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.matheustgp.brasillauncher.crash

/** Algo que o log do jogo indica como causa provável do crash e que o launcher sabe tentar consertar. */
sealed class CrashIssue {
    /** Falta o mod [depId] (o id do mod, que quase sempre é o "slug" no Modrinth), pedido por [requestedBy]. */
    data class MissingDependency(val depId: String, val requestedBy: String?) : CrashIssue()

    /** O mod do arquivo [jarName] usa uma biblioteca nativa que o Android não tem (ex.: Physics Mod / PhysX). */
    /** [library]: o nome da biblioteca que faltou (ex.: `libgnome-keyring.so`), quando a mensagem de erro traz. */
    data class NativeMod(val jarName: String, val library: String? = null) : CrashIssue()

    /**
     * Uma biblioteca nativa que o Android não carrega falhou e a pilha só traz ids de módulo (ex.: `sable_rapier`, `sable`), sem
     * o nome do arquivo. [modIds] são os candidatos, do mais próximo do erro ao mais distante; quem tem acesso a `mods/` acha
     * o jar pelo id (`mods.toml`).
     */
    data class NativeModIds(val modIds: List<String>, val library: String? = null) : CrashIssue()

    /** O mod ([modId] e/ou [jarName]) foi compilado para o Java [requiredMajor], mais novo que o da instância. */
    data class NeedsNewerJava(val modId: String?, val jarName: String?, val requiredMajor: Int) : CrashIssue()

    /** Um mixin do mod [modId] não pôde ser aplicado em outro mod/classe (incompatibilidade entre mods). */
    data class MixinFailed(val modId: String) : CrashIssue()

    /**
     * A configuração de mixins [config] (ex.: `changed.mixins.json`) não se aplicou: o mixin [mixin] não achou o que
     * procurava em [target] (ex.: `net.minecraft.client.renderer.LevelRenderer`). [member] é o método/campo que faltou
     * (`m_194362_`), quando o erro diz. Quem tem acesso a `mods/` acha o jar pelo arquivo do config.
     */
    data class MixinConfigFailed(val config: String, val mixin: String?, val target: String?, val member: String?) : CrashIssue()

    /** O Forge/Fabric informou que o mod [modId] falhou ao carregar. */
    data class ModFailed(val modId: String) : CrashIssue()

    /**
     * O jogo/mod tentou carregar a classe [className] e ela não existe (ClassNotFoundException/NoClassDefFoundError):
     * quase sempre falta outro arquivo ou módulo do mod, ou um mod de que ele depende. [culprit] é a classe do mod
     * que pediu (primeira linha da pilha fora do jogo/JDK), quando dá para saber.
     */
    data class MissingClass(val className: String, val culprit: String?) : CrashIssue()

    /**
     * Um mod do ModLoader/FML antigo ([modClass], ex.: `mod_NotEnoughItems`) lançou uma exceção ao iniciar; [reason] é a
     * causa (ex.: `IllegalArgumentException: URI is not hierarchical`). O jogo costuma parar na tela da Mojang.
     */
    data class ModInitFailed(val modClass: String, val reason: String) : CrashIssue()

    /**
     * Um método ou campo do Minecraft que o jogo/mod chamou não existe (`NoSuchMethodError`/`NoSuchFieldError`).
     * [owner] é a classe (null quando o Java só dá o nome do campo) e [member] o método/campo. Com OptiFine na pasta,
     * quase sempre é ele substituindo a classe por uma versão mais antiga que a do Forge/mods.
     */
    data class MinecraftMemberMissing(val owner: String?, val member: String, val isField: Boolean) : CrashIssue()
}

data class CrashAnalysis(
    /** Pasta do jogo (a que tem `mods/`), lida da linha "Game Path" do log; null se não apareceu. */
    val gameDir: String?,
    val minecraftVersion: String?,
    val loader: String?,
    /** Versão do loader ("47.4.29"), da linha "Minecraft Info" do log. */
    val loaderVersion: String? = null,
    /** Nome da instância (pasta em `versions/`), da linha "Selected Minecraft version" do log. */
    val versionName: String? = null,
    val issues: List<CrashIssue>
)

/** Lê o texto do `latestlog.txt` e procura causas de crash que dá para resolver baixando ou desativando mods. */
object CrashAnalyzer {
    /** Ids que são da plataforma, não de um mod que se possa baixar. */
    private val PLATFORM_IDS = setOf(
        "minecraft", "forge", "neoforge", "fml", "javafml", "lowcodefml", "mclanguage", "java",
        "fabricloader", "fabric-loader", "fabric_loader", "quilt_loader", "quilt-loader", "fabric-language-kotlin-dummy"
    )

    private val GAME_PATH = Regex("""Game Path: (.+?) \(Isolation""")
    private val MC_INFO = Regex("""Minecraft Info: ([^,\s]+)(?:, (\S+) - (\S+))?""")
    // Java 17+: "NoSuchMethodError: 'net.minecraft.resources.ResourceLocation net.minecraft.resources.ResourceLocation.parse(java.lang.String)'"
    // Java 8: "NoSuchMethodError: net.minecraft.util.ResourceLocation.parse(Ljava/lang/String;)..."
    private val NO_SUCH_METHOD = Regex("""NoSuchMethodError: '?(?:[\w$.\[\]]+ )?([\w$./]+)\.([\w$<>]+)\(""")
    // "NoSuchFieldError: f_12345_" ou (Java 21) "NoSuchFieldError: Class net.minecraft.X does not have member field 'int y'"
    private val NO_SUCH_FIELD = Regex("""NoSuchFieldError: (?:Class ([\w$.]+) does not have member field '(?:\S+ )?([\w$]+)'|([\w$]+))""")

    // Forge/NeoForge (1.17+): "Mod ID: 'create', Requested by: 'foo', Expected range: '[1,)', Actual version: '[MISSING]'"
    private val FORGE_MISSING = Regex("""Mod ID: '([^']+)', Requested by: '([^']+)', Expected range: '[^']*', Actual version: '\[MISSING]'""")
    // Forge antigo / NeoForge: "Mod foo requires create 1.0 or above" seguido de "Currently, create is not installed"
    private val FORGE_REQUIRES = Regex("""Mod (\S+) requires (\S+) [^\r\n]*?\r?\n[^\r\n]*?(?:is not installed|is missing)""")
    // Fabric/Quilt: "Mod 'Foo' (foo) 1.0 requires version 0.5 or later of mod 'Bar' (bar), which is missing!"
    // O dependente vem entre aspas ("of mod 'Bar' (bar)") ou só com o id ("of voicechat"); grupos: 1 = quem pede, 2/3 = id
    private val FABRIC_MISSING = Regex("""Mod '[^']*' \(([^)]+)\)[^\r\n]*? requires [^\r\n]*?of (?:mod )?(?:'[^']*' \(([^)]+)\)|([\w.\-]+)), which is missing""")

    private val CLASS_VERSION = Regex("""UnsupportedClassVersionError: \S+ has been compiled by a more recent version of the Java Runtime \(class file version (\d+)""")
    // "Mixin apply for mod legacyskins failed ..." (Fabric/Forge com Mixin 0.8)
    private val MIXIN_FAILED = Regex("""Mixin apply for mod (\S+) failed""")
    // Linhas de erro do Mixin (Forge/NeoForge/Fabric): onde procurar "config.json:Mixin"
    private val MIXIN_ERROR_LINE = Regex("""InvalidMixinException|MixinApplyError|InvalidInjectionException|InjectionError|MixinTransformerError|Mixin apply (?:for mod \S+ )?failed|FAILED during|Critical injection failure""")
    // "changed.mixins.json:client.LevelRendererMixin" (config e mixin)
    private val MIXIN_REF = Regex("""([\w\-/.]+\.json):([\w$.]+)""")
    private val MIXIN_TARGET = listOf(
        Regex("""target class ([\w$./]+?)\.?(?:\s|$)"""),
        Regex("""\.json:[\w$.]+ -> ([\w$./]+)"""),
        Regex("""in target ([\w$./]+)""")
    )
    // "@Shadow method m_194362_", "@Shadow field foo", "@Inject ... target method bar"
    private val MIXIN_MEMBER = Regex("""@\w+ (?:method|field) ([\w$<>]+)""")
    private val PROVIDED_BY = Regex("""provided by '([^']+)'""")
    private val SELECTED_VERSION = Regex("""Selected Minecraft version: (.+)""")
    private val NATIVE_FAIL = Regex("""UnsatisfiedLinkError|Failed loading native|Failed to load native""")
    // Nome da biblioteca nas mensagens mais comuns: dlopen do Android, System.loadLibrary, extratores de mods e o caminho direto
    private val NATIVE_LIB_NAME = listOf(
        Regex("""library "([^"]+)" not found"""),
        Regex("""no (\S+) in java\.library\.path"""),
        Regex("""Native library \(([^)]+)\) not found"""),
        Regex("""Can't load library: (\S+)"""),
        Regex("""UnsatisfiedLinkError: (/\S+\.so)"""),
        Regex("""(lib[\w.+\-]+\.so)""")
    )

    /** A biblioteca nativa citada na linha do erro ou nas próximas ("Caused by"), só o nome do arquivo. */
    private fun nativeLibraryName(lines: List<String>, from: Int): String? {
        for (j in from until minOf(lines.size, from + 6)) {
            for (re in NATIVE_LIB_NAME) {
                val raw = re.find(lines[j])?.groupValues?.get(1) ?: continue
                val name = raw.substringAfterLast('/')
                if (name.isNotBlank()) return name
            }
        }
        return null
    }
    private val STACK_JAR = Regex("""~\[([^\]%!/]+\.jar)""")
    // "Foo Mod (foo) has failed to load correctly"
    private val MOD_FAILED = Regex("""\((\w[\w.\-]*)\) has failed to load correctly""")

    // "java.lang.NoClassDefFoundError: buildcraft/silicon/TileLaser" ou "java.lang.ClassNotFoundException: buildcraft.silicon.TileLaser"
    private val MISSING_CLASS = Regex("""(?:NoClassDefFoundError|ClassNotFoundException): ([\w$.\-/]+)""")
    // "\tat BuildCraftCore.initialize(BuildCraftCore.java:194)"
    private val STACK_FRAME = Regex("""^\s*at ([\w$.]+)\.[\w$<>]+\(""")
    private val NOT_A_MOD_CLASS = listOf(
        "java.", "javax.", "sun.", "com.sun.", "jdk.", "org.lwjgl.", "net.minecraft.", "cpw.", "net.minecraftforge.",
        "org.objectweb.", "kotlin."
    )

    // "\tat mod_NotEnoughItems.load(mod_NotEnoughItems.java:39)" logo acima de "ModLoaderModContainer.init(...)"
    private val MOD_INIT_FRAME = Regex("""^\s*at ([\w$.]+)\.(?:load|initialize|modsLoaded|preInit|init|postInit)\(""")
    private val MOD_CONTAINER_FRAME = Regex("""ModLoaderModContainer\.(?:preInit|init|postInit)|FMLModContainer\.(?:preInit|init|postInit)""")
    private val CAUSED_BY = Regex("""^\s*Caused by: (.+)""")

    /** Jars que aparecem em qualquer stacktrace e nunca são "o mod culpado". */
    private fun isInfrastructureJar(name: String): Boolean {
        val n = name.lowercase()
        return n.startsWith("jna") || n.startsWith("lwjgl") || n.startsWith("forge-") || n.startsWith("fmlloader") ||
            n.startsWith("fmlcore") || n.startsWith("javafmllanguage") || n.startsWith("modlauncher") ||
            n.startsWith("client-") || n.startsWith("neoforge-") || n.startsWith("minecraft")
    }

    /**
     * @param modsJarNames nomes dos arquivos que existem em `mods/`: só eles contam como "mod culpado" (um jar de
     * biblioteca que aparece na pilha mas não está em `mods/` não pode ser desativado).
     */
    fun analyze(log: String, modsJarNames: Set<String> = emptySet()): CrashAnalysis {
        val issues = LinkedHashSet<CrashIssue>()

        for (m in FORGE_MISSING.findAll(log)) addMissing(issues, m.groupValues[1], m.groupValues[2])
        for (m in FORGE_REQUIRES.findAll(log)) addMissing(issues, m.groupValues[2], m.groupValues[1])
        for (m in FABRIC_MISSING.findAll(log)) addMissing(issues, m.groupValues[2].ifEmpty { m.groupValues[3] }, m.groupValues[1])

        // Falha de biblioteca nativa: o primeiro jar de mod na pilha logo depois da linha do erro
        val lines = log.lines()
        val nativeMods = LinkedHashMap<String, String?>() // jar -> biblioteca que faltou
        val nativeIds = ArrayList<Pair<List<String>, String?>>()
        for ((i, line) in lines.withIndex()) {
            if (!NATIVE_FAIL.containsMatchIn(line)) continue
            val library = nativeLibraryName(lines, i)
            var found = false
            for (j in i until minOf(lines.size, i + 25)) {
                val jar = STACK_JAR.find(lines[j])?.groupValues?.get(1)?.let(::decodeJar) ?: continue
                if (isInfrastructureJar(jar)) continue
                if (modsJarNames.isEmpty() || jar in modsJarNames) { if (nativeMods[jar] == null) nativeMods[jar] = library; found = true; break }
            }
            // Sem o nome do jar na pilha (NeoForge/JPMS escreve só "at MC-BOOTSTRAP//pacote.Classe"): liga o pacote da classe
            // ao arquivo de `mods/` (ex.: me.decce.progresspeek -> progresspeek-1.0.1+1.21.1-neoforge.jar)
            if (!found && modsJarNames.isNotEmpty()) {
                for (j in i until minOf(lines.size, i + 25)) {
                    val cls = MODULAR_FRAME.find(lines[j])?.groupValues?.get(1) ?: continue
                    if (NOT_A_MOD_CLASS.any { cls.startsWith(it) }) continue
                    val jar = jarForPackage(cls, modsJarNames) ?: continue
                    if (nativeMods[jar] == null) nativeMods[jar] = library
                    found = true
                    break
                }
            }
            // Ainda sem dono: os ids de módulo das linhas "at TRANSFORMER/sable@2.0.1/..." (o id do mod é o nome do módulo)
            if (!found) {
                val ids = LinkedHashSet<String>()
                for (j in i until minOf(lines.size, i + 25)) {
                    val id = MODULE_FRAME.find(lines[j])?.groupValues?.get(1) ?: continue
                    if (id.lowercase() !in PLATFORM_IDS && !id.startsWith("fml_") && !id.startsWith("java.") && !id.startsWith("org.") && !id.startsWith("cpw.")) ids += id
                }
                if (ids.isNotEmpty()) nativeIds += ids.toList() to library
            }
        }
        nativeMods.forEach { (jar, library) -> issues += CrashIssue.NativeMod(jar, library) }
        if (nativeMods.isEmpty()) nativeIds.firstOrNull()?.let { (ids, library) -> issues += CrashIssue.NativeModIds(ids, library) }

        // Mod compilado para um Java mais novo que o da instância (class file version 65 = Java 21)
        val allLines = log.lines()
        for ((i, line) in allLines.withIndex()) {
            val major = (CLASS_VERSION.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue) - 44
            val window = allLines.subList(maxOf(0, i - 12), minOf(allLines.size, i + 30))
            val modId = window.firstNotNullOfOrNull { PROVIDED_BY.find(it)?.groupValues?.get(1) }
            val jar = window.firstNotNullOfOrNull { l -> STACK_JAR.find(l)?.groupValues?.get(1)?.let(::decodeJar)?.takeIf { !isInfrastructureJar(it) && (modsJarNames.isEmpty() || it in modsJarNames) } }
            if (major > 8) issues += CrashIssue.NeedsNewerJava(modId, jar, major)
        }

        // Mixin de um mod que não aplicou (incompatibilidade com outro mod do pacote)
        MIXIN_FAILED.findAll(log).map { it.groupValues[1] }.distinct().take(3)
            .filter { it !in PLATFORM_IDS }
            .forEach { issues += CrashIssue.MixinFailed(it) }

        // Mixin do Forge/NeoForge (o log não diz o mod, só o arquivo de config): "Mixin [changed.mixins.json:X] ... FAILED",
        // "InvalidMixinException: @Shadow method m_194362_ in changed.mixins.json:X was not located in the target class ..."
        findMixinConfigFailures(lines).take(3).forEach { issues += it }

        // Mod que falhou ao carregar, se ainda não explicado pelos casos acima
        if (issues.none { it is CrashIssue.NativeMod || it is CrashIssue.NativeModIds || it is CrashIssue.NeedsNewerJava || it is CrashIssue.MixinFailed || it is CrashIssue.MixinConfigFailed }) {
            MOD_FAILED.findAll(log).map { it.groupValues[1] }.distinct().take(3)
                .filter { it !in PLATFORM_IDS }
                .forEach { issues += CrashIssue.ModFailed(it) }
        }

        // Classe que não existe: só é a explicação se nada mais específico foi achado
        if (issues.none { it is CrashIssue.MissingDependency || it is CrashIssue.NativeMod || it is CrashIssue.NativeModIds || it is CrashIssue.NeedsNewerJava || it is CrashIssue.MixinFailed || it is CrashIssue.MixinConfigFailed }) {
            findMissingClasses(lines).take(3).forEach { issues += it }
        }

        findMemberMissing(lines).take(2).forEach { issues += it }

        // Mod antigo que falhou ao iniciar: só se não há uma explicação melhor (classe ausente, dependência...)
        if (issues.isEmpty()) findModInitFailures(lines).take(2).forEach { issues += it }

        val mc = MC_INFO.find(log)
        return CrashAnalysis(
            gameDir = GAME_PATH.find(log)?.groupValues?.get(1),
            minecraftVersion = mc?.groupValues?.get(1),
            loader = mc?.groupValues?.get(2)?.ifEmpty { null },
            loaderVersion = mc?.groupValues?.get(3)?.ifEmpty { null },
            versionName = SELECTED_VERSION.find(log)?.groupValues?.get(1)?.trim(),
            issues = issues.toList()
        )
    }

    // "\tat MC-BOOTSTRAP//me.decce.progresspeek.core.LibDBus.<clinit>(LibDBus.java:9)" (com ou sem módulo antes da classe)
    private val MODULAR_FRAME = Regex("""^\s*at (?:\S*/)?([\w$.]+)\.[\w$<>]+\(""")
    // "	at TRANSFORMER/sable_rapier@1.21.1-2.0.1/dev.ryanhcode...": grupo 1 = id do módulo (o id do mod no NeoForge/Forge)
    private val MODULE_FRAME = Regex("""^\s*at (?:[\w.\-]+/)?([\w.\-]+)@[^/\s]+/[\w${'$'}.]+\.[\w${'$'}<>]+\(""")
    private val GENERIC_SEGMENTS = setOf("common", "client", "server", "loader", "internal", "interop", "platform", "neoforge", "forge", "fabric")

    /** O arquivo de `mods/` cujo nome contém um segmento do pacote de [className]; null se nenhum ou se for ambíguo. */
    private fun jarForPackage(className: String, modsJarNames: Set<String>): String? {
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val jars = modsJarNames.map { it to norm(it) }
        for (segment in className.split('.').dropLast(1)) {
            val seg = norm(segment)
            if (seg.length < 6 || seg in GENERIC_SEGMENTS) continue
            val hits = jars.filter { seg in it.second }
            if (hits.size == 1) return hits[0].first
        }
        return null
    }

    /** Exceções que saíram do `load`/`initialize` de um mod (a pilha desse mod fica logo acima da do contêiner do FML). */
    private fun findModInitFailures(lines: List<String>): List<CrashIssue.ModInitFailed> {
        val found = LinkedHashMap<String, String>()
        for ((i, line) in lines.withIndex()) {
            val cls = MOD_INIT_FRAME.find(line)?.groupValues?.get(1) ?: continue
            if (NOT_A_MOD_CLASS.any { cls.startsWith(it) } || cls.startsWith("cpw.")) continue
            if ((i + 1 until minOf(lines.size, i + 4)).none { MOD_CONTAINER_FRAME.containsMatchIn(lines[it]) }) continue
            // Causa: o último "Caused by" desta pilha; sem ele, a linha da exceção acima dos "at"
            val end = (i + 1 until minOf(lines.size, i + 30)).firstOrNull { j -> lines[j].isNotBlank() && !lines[j].startsWith("\t") && !lines[j].startsWith(" ") && !CAUSED_BY.containsMatchIn(lines[j]) } ?: minOf(lines.size, i + 30)
            val cause = (i + 1 until end).mapNotNull { CAUSED_BY.find(lines[it])?.groupValues?.get(1) }.lastOrNull()
                ?: (i - 1 downTo maxOf(0, i - 8)).map { lines[it] }.firstOrNull { it.isNotBlank() && !it.startsWith("\t") && !it.startsWith(" ") }
            val reason = (cause ?: "?").trim().removePrefix("java.lang.").removePrefix("java.io.").take(160)
            val topClass = cls.substringBefore('$')
            if (topClass !in found) found[topClass] = reason
        }
        return found.map { (cls, reason) -> CrashIssue.ModInitFailed(cls, reason) }
    }

    /** Configs de mixin que falharam (uma por config; o alvo e o membro vêm da linha do erro ou das próximas). */
    private fun findMixinConfigFailures(lines: List<String>): List<CrashIssue.MixinConfigFailed> {
        val found = LinkedHashMap<String, CrashIssue.MixinConfigFailed>()
        for ((i, line) in lines.withIndex()) {
            if (!MIXIN_ERROR_LINE.containsMatchIn(line)) continue
            val ref = MIXIN_REF.find(line) ?: continue
            val config = ref.groupValues[1].substringAfterLast('/')
            // Ignora refmaps e o próprio json do Mixin/loader
            if (config.endsWith(".refmap.json") || config == "mixins.json") continue
            val window = lines.subList(i, minOf(lines.size, i + 4))
            val target = window.firstNotNullOfOrNull { l -> MIXIN_TARGET.firstNotNullOfOrNull { it.find(l)?.groupValues?.get(1) } }
                ?.replace('/', '.')?.trimEnd('.')
            val member = window.firstNotNullOfOrNull { MIXIN_MEMBER.find(it)?.groupValues?.get(1) }
            val old = found[config]
            // Fica com a linha mais completa (a do InvalidMixinException traz alvo e membro; a do "FAILED during" não)
            if (old == null || (old.target == null && target != null) || (old.member == null && member != null)) {
                found[config] = CrashIssue.MixinConfigFailed(config, ref.groupValues[2], target ?: old?.target, member ?: old?.member)
            }
        }
        return found.values.toList()
    }

    /** Métodos/campos do Minecraft que não existem (um por membro; o erro costuma sair repetido nos "Caused by"). */
    private fun findMemberMissing(lines: List<String>): List<CrashIssue.MinecraftMemberMissing> {
        val found = LinkedHashMap<String, CrashIssue.MinecraftMemberMissing>()
        for (line in lines) {
            NO_SUCH_METHOD.find(line)?.let { m ->
                val owner = m.groupValues[1].replace('/', '.')
                if (owner.startsWith("net.minecraft.") || owner.startsWith("com.mojang.")) {
                    found.getOrPut("$owner#${m.groupValues[2]}") { CrashIssue.MinecraftMemberMissing(owner, m.groupValues[2], false) }
                }
            }
            NO_SUCH_FIELD.find(line)?.let { m ->
                val owner = m.groupValues[1].ifEmpty { null }
                val name = m.groupValues[2].ifEmpty { m.groupValues[3] }
                if (owner == null || owner.startsWith("net.minecraft.") || owner.startsWith("com.mojang.")) {
                    found.getOrPut("$owner#$name") { CrashIssue.MinecraftMemberMissing(owner, name, true) }
                }
            }
        }
        return found.values.toList()
    }

    /** Classes ausentes (sem repetir; o mesmo erro costuma sair duas vezes: o próprio e o "Caused by"). */
    private fun findMissingClasses(lines: List<String>): List<CrashIssue.MissingClass> {
        val found = LinkedHashMap<String, String?>()
        for ((i, line) in lines.withIndex()) {
            val name = MISSING_CLASS.find(line)?.groupValues?.get(1)?.replace('/', '.') ?: continue
            if (NOT_A_MOD_CLASS.any { name.startsWith(it) && it != "net.minecraft." && it != "net.minecraftforge." }) continue
            val culprit = (i + 1 until minOf(lines.size, i + 16)).firstNotNullOfOrNull { j ->
                STACK_FRAME.find(lines[j])?.groupValues?.get(1)?.takeIf { cls -> NOT_A_MOD_CLASS.none { cls.startsWith(it) } }
            }
            if (name !in found || (found[name] == null && culprit != null)) found[name] = culprit
        }
        return found.map { (cls, culprit) -> CrashIssue.MissingClass(cls, culprit) }
    }

    private fun addMissing(into: MutableSet<CrashIssue>, depId: String, requestedBy: String?) {
        if (depId.lowercase() in PLATFORM_IDS) return
        into += CrashIssue.MissingDependency(depId, requestedBy)
    }

    /** O log mostra `nome.jar%23396` (o `#396` do sistema de arquivos virtual); o nome de verdade é só o que vem antes. */
    private fun decodeJar(raw: String): String = raw.substringBefore("%23").substringBefore('#')
}
