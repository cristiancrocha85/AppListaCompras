package br.listacompras.app

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.tasks.await

/*
 * Conta Google é OPCIONAL: serve para não perder as listas ao trocar de celular ou reinstalar o app.
 * Quem entrou sem conta pode "ligar" a conta Google depois, e continua com as mesmas listas.
 */
object ContaGoogle {
    class JaUsada(val credencial: AuthCredential) : Exception("Essa conta Google já está ligada a outro usuário do app.")

    private suspend fun credencial(activity: Activity): AuthCredential {
        // O "default_web_client_id" vem do google-services.json (aparece depois de ativar o login Google no Firebase)
        val idRecurso = activity.resources.getIdentifier("default_web_client_id", "string", activity.packageName)
        if (idRecurso == 0) throw ErroApp("O login com a conta Google ainda não foi ativado neste app.")
        val opcao = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(activity.getString(idRecurso))
            .build()
        val pedido = GetCredentialRequest.Builder().addCredentialOption(opcao).build()
        val resposta = try {
            CredentialManager.create(activity).getCredential(activity, pedido)
        } catch (e: GetCredentialCancellationException) {
            throw ErroApp("Cancelado.")
        } catch (e: NoCredentialException) {
            throw ErroApp("Nenhuma conta Google neste celular. Adicione uma nas configurações do Android.")
        }
        val c = resposta.credential
        if (c !is CustomCredential || c.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            throw ErroApp("Resposta inesperada do login Google.")
        val token = GoogleIdTokenCredential.createFrom(c.data).idToken
        return GoogleAuthProvider.getCredential(token, null)
    }

    /** Liga a conta Google ao usuário atual (as listas continuam as mesmas). */
    suspend fun ligar(activity: Activity) {
        val cred = credencial(activity)
        val atual = Firebase.auth.currentUser ?: throw ErroApp("Entre no app primeiro.")
        try {
            atual.linkWithCredential(cred).await()
        } catch (e: FirebaseAuthUserCollisionException) {
            throw JaUsada(e.updatedCredential ?: cred)
        }
    }

    /** Entra com a conta Google (por exemplo, num celular novo). */
    suspend fun entrar(activity: Activity) {
        Firebase.auth.signInWithCredential(credencial(activity)).await()
    }

    /** Troca para a conta que já existia (as listas sem conta deste celular ficam para trás). */
    suspend fun entrarCom(credencial: AuthCredential) {
        Firebase.auth.signInWithCredential(credencial).await()
    }
}
