package com.elf.assistant.auth

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import com.elf.assistant.core.model.Settings
import com.microsoft.identity.client.*
import com.microsoft.identity.client.exception.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Autorisations déléguées, toutes en lecture seule, demandées progressivement. */
object Scopes {
    val MAIL = listOf("User.Read", "Mail.Read")
    val CALENDAR = listOf("Calendars.Read")
    val TODO = listOf("Tasks.Read")
    /** Liste intégralement exigée par la documentation de l'API Copilot Chat. */
    val COPILOT = listOf(
        "Sites.Read.All", "Mail.Read", "People.Read.All", "OnlineMeetingTranscript.Read.All",
        "Chat.Read", "ChannelMessage.Read.All", "ExternalItem.Read.All",
    )
    fun base(s: Settings) = MAIL + CALENDAR + if (s.includeTodo) TODO else emptyList()
}

class AuthRequiredException(message: String) : Exception(message)

interface TokenSource { suspend fun token(scopes: List<String>, forceRefresh: Boolean = false): String }

data class Account(val name: String, val email: String)

/** OAuth 2.0 avec PKCE, cache et stockage des jetons assurés par MSAL. Aucun secret ni mot de passe dans l'application. */
class MsalAuth(private val context: Context, private val settings: suspend () -> Settings) : TokenSource {
    private val mutex = Mutex()
    private var app: Pair<String, ISingleAccountPublicClientApplication>? = null

    private suspend fun client(): ISingleAccountPublicClientApplication = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = settings()
            if (!isConfigured(s)) throw AuthRequiredException("Identifiants Microsoft Entra non configurés")
            val key = "${s.clientId}|${s.tenantId}"
            app?.takeIf { it.first == key }?.second ?: run {
                val file = File(context.filesDir, "msal_config.json").apply { writeText(config(s.clientId.trim(), s.tenantId.trim(), redirectUri(context))) }
                try { PublicClientApplication.createSingleAccountPublicClientApplication(context, file) } catch (e: MsalException) { throw translate(e) }
                    .also { app = key to it }
            }
        }
    }

    suspend fun account(): Account? = runCatching {
        val c = client(); withContext(Dispatchers.IO) { c.currentAccount.currentAccount }?.let { Account((it.claims?.get("name") as? String).orEmpty(), it.username) }
    }.getOrNull()

    override suspend fun token(scopes: List<String>, forceRefresh: Boolean): String {
        val c = client()
        return withContext(Dispatchers.IO) {
            try {
                val account = c.currentAccount.currentAccount ?: throw AuthRequiredException("Connexion à Microsoft requise")
                c.acquireTokenSilent(AcquireTokenSilentParameters.Builder().withScopes(scopes).forAccount(account).fromAuthority(account.authority).forceRefresh(forceRefresh).build()).accessToken
            } catch (e: MsalException) { throw translate(e) }
        }
    }

    /** Première connexion, ou extension de consentement si un compte est déjà connecté. */
    suspend fun signIn(activity: Activity, scopes: List<String>): Account {
        val c = client()
        val known = withContext(Dispatchers.IO) { c.currentAccount.currentAccount }
        return suspendCancellableCoroutine { k ->
            val p = SignInParameters.builder().withActivity(activity).withScopes(scopes).withCallback(object : AuthenticationCallback {
                override fun onSuccess(r: IAuthenticationResult) = k.resume(Account((r.account.claims?.get("name") as? String).orEmpty(), r.account.username))
                override fun onError(e: MsalException) = k.resumeWithException(translate(e))
                override fun onCancel() = k.resumeWithException(AuthRequiredException("Connexion annulée"))
            }).build()
            if (known == null) c.signIn(p) else c.signInAgain(p)
        }
    }

    suspend fun signOut() {
        val c = runCatching { client() }.getOrNull() ?: return
        withContext(Dispatchers.IO) { runCatching { if (c.currentAccount.currentAccount != null) c.signOut() } }
        app = null
        File(context.filesDir, "msal_config.json").delete()
    }

    private fun translate(e: MsalException): Exception = when (e) {
        is MsalIntuneAppProtectionPolicyRequiredException -> AuthRequiredException("Votre organisation exige une protection Intune que cette application personnelle ne fournit pas.")
        is MsalDeclinedScopeException -> AuthRequiredException("Autorisations refusées : ${e.declinedScopes.joinToString()}")
        is MsalUiRequiredException -> AuthRequiredException("Reconnexion ou consentement requis (${e.errorCode})")
        is MsalClientException -> if (e.errorCode == MsalClientException.DEVICE_NETWORK_NOT_AVAILABLE || e.errorCode == MsalClientException.IO_ERROR) IOException("Réseau indisponible") else AuthRequiredException("Configuration MSAL : ${e.errorCode}")
        else -> AuthRequiredException("Microsoft Entra : ${e.errorCode}")
    }

    companion object {
        private val GUID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        private val DOMAIN = Regex("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")
        fun validClientId(s: String) = GUID.matches(s.trim())
        fun validTenant(s: String) = GUID.matches(s.trim()) || DOMAIN.matches(s.trim())
        fun isConfigured(s: Settings) = validClientId(s.clientId) && validTenant(s.tenantId)

        fun config(clientId: String, tenant: String, redirect: String): String = buildJsonObject {
            put("client_id", clientId)
            put("redirect_uri", redirect)
            put("broker_redirect_uri_registered", true)
            put("authorization_user_agent", "DEFAULT")
            put("account_mode", "SINGLE")
            putJsonArray("authorities") {
                addJsonObject {
                    put("type", "AAD"); put("default", true)
                    putJsonObject("audience") { put("type", "AzureADMyOrg"); put("tenant_id", tenant) }
                }
            }
            putJsonObject("logging") { put("pii_enabled", false); put("log_level", "ERROR"); put("logcat_enabled", false) }
        }.toString()

        /** Empreinte réelle de l'APK installé : à déclarer dans Entra ID, affichée dans les réglages. */
        fun signatureHash(context: Context): String {
            val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val cert = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray() ?: return ""
            return Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest(cert), Base64.NO_WRAP)
        }

        fun redirectUri(context: Context) = "msauth://${context.packageName}/" + URLEncoder.encode(signatureHash(context), "UTF-8")
    }
}
