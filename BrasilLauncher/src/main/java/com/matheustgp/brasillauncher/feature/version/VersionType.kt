package com.matheustgp.brasillauncher.feature.version

enum class VersionType {
    RELEASE, SNAPSHOT, BETA, ALPHA,

    /** Edições de brincadeira da Mojang (1º de abril): Potato, Craftmine, Infinite... */
    SPECIAL,

    /** Versões do Minecraft em Rust (Horizon e o motor próprio): não vêm do manifesto da Mojang, veja game/RustGames.kt */
    RUST;

    companion object {
        private val jokeIds = setOf("23w13a_or_b", "3D Shareware v1.34", "1.RV-Pre1", "15w14a")
        private val jokeRegex = Regex("""^\d\dw\d\d[a-z]{2,}$""") // ex.: 24w14potato, 25w14craftmine

        /** O manifesto da Mojang não marca as versões de brincadeira: elas vêm como "snapshot", então o id decide. */
        fun isJoke(id: String) = id in jokeIds || jokeRegex.matches(id)
    }
}
