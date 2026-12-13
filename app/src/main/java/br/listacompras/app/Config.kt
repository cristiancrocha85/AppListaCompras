package br.listacompras.app

import android.net.Uri

class ErroApp(msg: String) : Exception(msg)

object Config {
    /** "oficial" ou "teste" (vem do build.gradle.kts). Cada um usa o seu projeto no Firebase. */
    const val AMBIENTE = BuildConfig.AMBIENTE
    val EH_TESTE get() = AMBIENTE == "teste"
    fun textoAmbiente() = if (EH_TESTE) "TESTE" else "Oficial"

    /** Repositório público do app (Releases com o .apk). */
    const val GITHUB_REPO = "cristiancrocha85/AppListaCompras"

    /** Páginas do GitHub Pages (pasta docs/ do repositório). */
    const val PAGINAS = "https://cristiancrocha85.github.io/AppListaCompras"
    const val PRIVACIDADE = "$PAGINAS/privacidade.html"
    val DOWNLOAD get() = "https://github.com/$GITHUB_REPO/releases" + if (EH_TESTE) "" else "/latest"

    /** Link que o usuário manda para convidar alguém para uma lista. */
    fun linkConvite(listaId: String, codigo: String): String =
        "$PAGINAS/convite.html?l=$listaId&c=$codigo" + if (EH_TESTE) "&t=1" else ""

    /** Lê lista e código de um link de convite (o da página ou o listacompras://convite). */
    fun lerConvite(txt: String?): Pair<String, String>? {
        val t = txt?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val inicio = t.indexOf("http").takeIf { it >= 0 } ?: t.indexOf(BuildConfig.ESQUEMA).takeIf { it >= 0 } ?: return null
        val uri = try { Uri.parse(t.substring(inicio).substringBefore(' ').substringBefore('\n')) } catch (_: Exception) { return null }
        val l = uri.getQueryParameter("l") ?: return null
        val c = uri.getQueryParameter("c") ?: return null
        return if (l.isNotBlank() && c.isNotBlank()) l to c else null
    }
}
