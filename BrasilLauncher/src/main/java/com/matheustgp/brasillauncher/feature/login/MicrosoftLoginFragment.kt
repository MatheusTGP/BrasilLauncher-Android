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

package com.matheustgp.brasillauncher.feature.login

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentBrasilMicrosoftLoginBinding
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin

/**
 * Login com a conta Microsoft: abre a página de login da Microsoft numa WebView e, quando ela redireciona de volta
 * com o código de autorização, volta para a tela de Contas e conclui o login em segundo plano
 * ([MicrosoftBackgroundLogin]: token Microsoft → Xbox Live → XSTS → Minecraft). O andamento aparece na barra de
 * progresso do launcher (`ProgressLayout.LOGIN_ACCOUNT`).
 */
class MicrosoftLoginFragment : Fragment(R.layout.fragment_brasil_microsoft_login) {
    private var _binding: FragmentBrasilMicrosoftLoginBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var finished = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentBrasilMicrosoftLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.loginClose.setOnClickListener { close() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (_binding?.loginWebview?.canGoBack() == true) binding.loginWebview.goBack() else close()
            }
        })

        binding.loginWebview.settings.javaScriptEnabled = true
        binding.loginWebview.webViewClient = LoginClient()

        if (savedInstanceState == null) startNewSession() else binding.loginWebview.restoreState(savedInstanceState)
    }

    /** Sempre começa sem sessão anterior, para permitir escolher/trocar de conta Microsoft. */
    private fun startNewSession() {
        CookieManager.getInstance().removeAllCookies {
            val webView = _binding?.loginWebview ?: return@removeAllCookies
            webView.clearHistory()
            webView.clearCache(true)
            webView.clearFormData()
            webView.loadUrl(
                "https://login.live.com/oauth20_authorize.srf" +
                        "?client_id=$CLIENT_ID" +
                        "&response_type=code" +
                        "&scope=service%3A%3Auser.auth.xboxlive.com%3A%3AMBI_SSL" +
                        "&redirect_url=https%3A%2F%2Flogin.live.com%2Foauth20_desktop.srf"
            )
        }
    }

    private fun close() {
        if (!finished) finished = true
        findNavController().popBackStack()
    }

    private fun onRedirect(uri: Uri) {
        if (finished) return
        val code = uri.getQueryParameter("code")
        val context = requireActivity()
        close()
        if (code.isNullOrEmpty()) {
            val reason = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
            Toast.makeText(context, reason ?: AppStrings.get(R.string.bl_login_cancelado), Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(context, R.string.account_login_start, Toast.LENGTH_SHORT).show()
        MicrosoftBackgroundLogin(false, code).performLogin(
            context, null,
            AccountsManager.doneListener,
            AccountsManager.errorListener
        )
    }

    private inner class LoginClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (url.startsWith(REDIRECT_SCHEME)) {
                onRedirect(request.url)
                return true
            }
            // O usuário tocou em "cancelar" na página da Microsoft
            if (url.contains("res=cancel")) {
                close()
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            _binding?.loginLoading?.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            _binding?.loginLoading?.visibility = View.GONE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        _binding?.loginWebview?.saveState(outState)
    }

    override fun onDestroyView() {
        _binding?.loginWebview?.apply {
            stopLoading()
            webViewClient = WebViewClient()
            destroy()
        }
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val CLIENT_ID = "00000000402b5328"
        const val REDIRECT_SCHEME = "ms-xal-$CLIENT_ID"
    }
}
