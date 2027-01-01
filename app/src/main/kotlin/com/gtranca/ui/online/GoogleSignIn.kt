package com.gtranca.ui.online

import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** A conta Google escolhida pelo jogador (§18.1). O [idToken] só vai para o nosso servidor, que o confere com o Google. */
class GoogleAccountPick(val idToken: String, val email: String)

/** Client OAuth **Web** do projeto (público): diz ao Google para qual servidor é o token. */
private const val SERVER_CLIENT_ID = "765029986627-a6s73siqbj8a812rpdo5frv1lvffhn3b.apps.googleusercontent.com"

/**
 * Abre a escolha de conta Google do Android. `null` = o jogador desistiu; qualquer outra falha é lançada (sem Google Play
 * Services, sem internet, ou o app sem cadastro no Google Cloud para esta assinatura).
 *
 * @param activity o contexto da tela: a escolha abre por cima dela.
 */
suspend fun pickGoogleAccount(activity: Context): GoogleAccountPick? {
    val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(SERVER_CLIENT_ID).build()).build()
    val credential = try {
        CredentialManager.create(activity).getCredential(activity, request).credential
    } catch (e: GetCredentialCancellationException) {
        // O Play Services informa como "cancelado" também a falta de cadastro do app, com o código [16].
        if (e.message.orEmpty().contains("[16]")) throw e.logged()
        return null
    } catch (e: androidx.credentials.exceptions.GetCredentialException) {
        throw e.logged()
    }
    check(credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) { "credencial inesperada" }
    return GoogleIdTokenCredential.createFrom(credential.data).let { GoogleAccountPick(it.idToken, it.id) }
}

private fun <T : Exception> T.logged(): T = also { Log.w("GoogleSignIn", "entrar com o Google falhou: ${it::class.simpleName}: ${it.message}") }
