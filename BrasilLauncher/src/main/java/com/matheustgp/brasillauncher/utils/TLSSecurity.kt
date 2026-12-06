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

package com.matheustgp.brasillauncher.utils

import android.util.Log
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Tira da lista de autoridades confiáveis as chaves públicas das CAs da eMudhra que vazaram (qualquer um com essas chaves
 * consegue emitir certificado "válido" para qualquer site). Vale para o launcher: `HttpsURLConnection` (via [install]) e
 * OkHttp (via [sslSocketFactory] e [trustManager]).
 *
 * Baseado no ZalithLauncher2 (commit cdddf78), que por sua vez segue a correção do HMCL:
 * https://github.com/HMCL-dev/HMCL/commit/0d20910ea302a907d6a01fec9244ab10d2993d5e
 */
object TLSSecurity {
    private const val TAG = "TLSSecurity"

    /** Chaves públicas bloqueadas: SubjectPublicKeyInfo em DER, em hexadecimal minúsculo. */
    private val BLOCKED_KEYS: Set<String> = setOf(
        // EM DV TLS CA - G3B
        "3076301006072a8648ce3d020106052b8104002203620004e79ed9c04a9773c4735e51111da85ac2" +
                "bd5e64ab374b80e12cbc2038ec1e4f0e3b812fc9859e1e67afb04e2f8bc97f7485ba65aa911ee8a4" +
                "e45b62d5cc03d56be678b3c38cb4dc937ca2460e238453c892935d29d44f91e15606b63ccedab468",
        // EM OV TLS CA - G3B
        "3076301006072a8648ce3d020106052b810400220362000473897aa0eb3cfdca8b12402ffaf0abc4" +
                "e1212baf8dee778ac9ee2d6db83fac280c5e05638ae7a2acd71c322a8e361cdeb9f69c4302b9dd8d" +
                "73d1cc6caab2cc0aee4e216ce979dd518a4af4b626e5684cdd658037ed0c854e4cc12f4cf8646d0d",
        // EM EV TLS CA - G3B
        "3076301006072a8648ce3d020106052b810400220362000425dba85a64d397da0b1052e9ea546e48" +
                "7befea9c9d9d68a0c5eadcfeef75a69bb5d6fc01f42bfbca6eb40bcd64c0767e36ffd05d97a813c5" +
                "aa0c6c9530e79cf5f0866468f13806420aa5c851840b1e252540e790e4b654c3852ed64af1e8657d",
        // EM DV TLS CA - G3C
        "3076301006072a8648ce3d020106052b81040022036200043a7a7862c8c44d324ddd69033a6782c0" +
                "efeefe4055e68a123fa0371ba3bd9194514ee172a433e3630f02bd188037d9e5149f9b77db94a281" +
                "df987b2fea888b74bdfe8fda4c1099ee6ca19566fe3ef0e5f6b09a556ccc8ba50561df1b2a441d01",
        // EM OV TLS CA - G3C
        "3076301006072a8648ce3d020106052b8104002203620004138251cd52ac9298c1c8aad977321deb" +
                "97e709bd0b4ca0aca55dc8ad51dcfc9d1589a1597e3a5120e1efd631c63e1835cacae29869a62e16" +
                "31e8a28181ab56616dc45d918abc09f3ab0e63cf792aa4dced7387be37bba569549f1c02b270ed67",
        // EM EV TLS CA - G3C
        "3076301006072a8648ce3d020106052b81040022036200042d56e829a6fb82c64a4697d960af951e" +
                "9067ae91f926d34306da48a8aaeb7869b6a67e6d27426e0442aa03b36e1988dff636514ee1cf07f5" +
                "ba4b3ff2a06645ae7d31d5866ad31aa3d246eb0b3177ee99cb7566c516ce74808a668f91f0c47fca",
        // EM OV CS CA - G3B
        "3076301006072a8648ce3d020106052b8104002203620004aabb0fb0666acfcf01fad52bfcfd4c2b" +
                "f2cb3c3497de73950e5819b61fe695098741c8c491439b34a0431caffe5bf9b4c1c8e8ae0001f9f4" +
                "dc8ad82c59f3639e96cd6c3d4db0cefec26c3d62517b37761372743f8e8add77b10064f2abe5e050",
        // EM OV CS CA - G3C
        "3076301006072a8648ce3d020106052b8104002203620004b9f0e0634702a69ca6aadd443cfd62c4" +
                "1b9ba4b20924697d7974e7691a126fb96afb3e34c2fd3bc5f483061f265dc2a58436347323510436" +
                "b28f04f3862363067980e2503e02532d6546235a7165a259a1ef496f741b5fdee7787208e4b8faef"
    )

    /** As mesmas chaves em bytes: comparar bytes é instantâneo (antes cada certificado do sistema virava texto hex). */
    private val BLOCKED_KEY_BYTES: List<ByteArray> by lazy { BLOCKED_KEYS.map { hex ->
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() } }
    }
    private val BLOCKED_KEY_SIZES: Set<Int> by lazy { BLOCKED_KEY_BYTES.mapTo(HashSet()) { it.size } }

    private val hardened: Pair<SSLContext, X509TrustManager> by lazy { createHardened() }

    val sslSocketFactory: SSLSocketFactory get() = hardened.first.socketFactory
    val trustManager: X509TrustManager get() = hardened.second

    /** Instala a verificação reforçada como padrão do processo (`HttpsURLConnection`, Glide e quem usa o padrão). */
    fun install() {
        val (context, _) = hardened
        SSLContext.setDefault(context)
        HttpsURLConnection.setDefaultSSLSocketFactory(context.socketFactory)
    }

    /** `true` se a chave pública do certificado é uma das CAs vazadas. */
    fun isBlockedCertificate(certificate: X509Certificate): Boolean {
        val encoded = certificate.publicKey.encoded ?: return true
        if (encoded.size !in BLOCKED_KEY_SIZES) return false
        return BLOCKED_KEY_BYTES.any { it.contentEquals(encoded) }
    }

    private fun createHardened(): Pair<SSLContext, X509TrustManager> {
        return try {
            val trustManager = ChainCheckingTrustManager(createPlatformTrustManager())
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(trustManager), null)
            context to trustManager
        } catch (failure: GeneralSecurityException) {
            Log.w(TAG, "TLS configuration failed; default TLS connections will be rejected", failure)
            try {
                val rejecting = RejectingTrustManager(failure)
                val context = SSLContext.getInstance("TLS")
                context.init(null, arrayOf<TrustManager>(rejecting), null)
                context to rejecting
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Failed to disable unprotected TLS connections", e)
            }
        }
    }

    /** Pega as âncoras de confiança do sistema, tira as chaves vazadas e monta de novo o gerenciador de confiança. */
    private fun createPlatformTrustManager(): X509TrustManager {
        val defaults = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        defaults.init(null as KeyStore?)
        val systemManager = defaults.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw GeneralSecurityException("No X509TrustManager in the default trust manager factory")

        // Nenhuma âncora do sistema é uma chave bloqueada (o normal: as CAs vazadas são intermediárias): usa o gerenciador
        // do sistema como está, sem remontar o KeyStore com todas as CAs. A cadeia continua conferida em ChainCheckingTrustManager.
        val issuers = systemManager.acceptedIssuers
        if (issuers.none { isBlockedCertificate(it) }) return systemManager

        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        store.load(null, null)
        issuers.forEachIndexed { index, certificate ->
            if (!isBlockedCertificate(certificate)) {
                store.setCertificateEntry("trusted-ca-$index", certificate)
            }
        }

        val hardenedFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        hardenedFactory.init(store)
        return hardenedFactory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw GeneralSecurityException("No X509TrustManager in the hardened trust manager factory")
    }

    /**
     * Depois da validação normal, confere a cadeia inteira contra as chaves bloqueadas: cobre caminhos montados por
     * assinatura cruzada que ainda chegariam a uma CA vazada mesmo com a âncora removida.
     */
    internal class ChainCheckingTrustManager(private val delegate: X509TrustManager) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate.checkClientTrusted(chain, authType)
            checkChain(chain)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate.checkServerTrusted(chain, authType)
            checkChain(chain)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            delegate.acceptedIssuers.filterNot { isBlockedCertificate(it) }.toTypedArray()

        private fun checkChain(chain: Array<X509Certificate>) {
            for (certificate in chain) {
                if (isBlockedCertificate(certificate)) {
                    throw CertificateException(
                        "Certificate uses a compromised CA public key: ${certificate.subjectX500Principal}"
                    )
                }
            }
        }
    }

    /** Se a configuração de TLS falhar: recusa qualquer certificado (melhor sem conexão do que sem verificação). */
    private class RejectingTrustManager(private val failure: GeneralSecurityException) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            throw CertificateException("TLS configuration failed", failure)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            throw CertificateException("TLS configuration failed", failure)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
