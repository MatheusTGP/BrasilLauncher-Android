package com.matheustgp.brasillauncher.event

/** Avisa que a lista de versões foi recarregada. O refresh roda em segundo plano: quem recebe precisa voltar para a thread de UI. */
class RefreshVersionsEvent(val mode: MODE) {
    enum class MODE {
        START, END
    }
}