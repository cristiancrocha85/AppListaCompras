package br.listacompras.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/*
 * Atualização pelo GitHub Releases: procura a release mais nova do próprio ambiente,
 * baixa o .apk anexado e abre o instalador do Android.
 *   oficial: tag "android-vX.Y.Z"        (release normal)
 *   teste:   tag "android-teste-vX.Y.Z"  (pré-lançamento)
 */
data class Atualizacao(val versao: String, val url: String, val notas: String, val arquivo: File? = null)

object Updater {
    private const val PREFIXO = BuildConfig.TAG_PREFIXO

    private fun partes(v: String): List<Int> =
        v.removePrefix(PREFIXO).removePrefix("v").split(".")
            .map { p -> p.filter { it.isDigit() }.ifEmpty { "0" }.toInt() }
            .let { it + List(maxOf(0, 3 - it.size)) { 0 } }

    private fun maior(a: String, b: String): Boolean {
        val x = partes(a); val y = partes(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private const val INTERVALO = 3 * 60 * 60 * 1000L   // 3 horas
    private var ultimaVez = 0L
    /** Versão que a pessoa mandou para "Depois": não pergunta de novo até o app ser reaberto do zero. */
    var adiada: String? = null

    /**
     * Procura (respeitando o intervalo) e, se tiver versão nova, já baixa quando a internet
     * não é cobrada (Wi-Fi). Devolve null se não tiver nada para mostrar agora.
     */
    suspend fun procurarEBaixar(ctx: Context): Atualizacao? {
        val a = verificar() ?: return null
        if (a.versao == adiada) return null
        if (!internetCobrada(ctx)) {
            try { return a.copy(arquivo = baixar(ctx, a) { }) } catch (_: Exception) { }
        }
        return a
    }

    private fun internetCobrada(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.isActiveNetworkMetered
    }

    suspend fun verificar(forcar: Boolean = false): Atualizacao? = withContext(Dispatchers.IO) {
        val agora = System.currentTimeMillis()
        if (!forcar && agora - ultimaVez < INTERVALO) return@withContext null
        val con = URL("https://api.github.com/repos/${Config.GITHUB_REPO}/releases?per_page=20")
            .openConnection() as HttpURLConnection
        con.setRequestProperty("Accept", "application/vnd.github+json")
        con.setRequestProperty("User-Agent", "ListaCompras-Android")
        con.connectTimeout = 15000; con.readTimeout = 20000
        if (con.responseCode != 200) throw ErroApp("GitHub respondeu ${con.responseCode}")
        val rels = JSONArray(con.inputStream.bufferedReader().readText())
        ultimaVez = agora   // só conta como verificado se deu certo (sem internet, tenta na próxima volta)
        for (i in 0 until rels.length()) {
            val r = rels.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (r.optBoolean("draft") || !tag.startsWith(PREFIXO)) continue
            if (r.optBoolean("prerelease") && !Config.EH_TESTE) continue
            if (!maior(tag, BuildConfig.VERSION_NAME)) return@withContext null
            val assets = r.optJSONArray("assets") ?: return@withContext null
            for (k in 0 until assets.length()) {
                val a = assets.getJSONObject(k)
                if (a.getString("name").endsWith(".apk"))
                    return@withContext Atualizacao(tag.removePrefix(PREFIXO),
                        a.getString("browser_download_url"), r.optString("body"))
            }
            return@withContext null
        }
        null
    }

    /** Baixa o APK. Devolve o arquivo baixado. */
    suspend fun baixar(ctx: Context, a: Atualizacao, progresso: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "atualizacoes").apply { mkdirs() }
        val arq = File(dir, (if (Config.EH_TESTE) "ListaComprasTeste-" else "ListaCompras-") + a.versao + ".apk")
        val pronto = File(dir, arq.name + ".ok")
        if (arq.exists() && pronto.exists()) { progresso(1f); return@withContext arq }   // já baixado antes
        dir.listFiles()?.forEach { it.delete() }   // tira versões velhas
        var url = a.url
        lateinit var con: HttpURLConnection
        var saltos = 0
        while (true) { // GitHub redireciona para outro servidor
            con = URL(url).openConnection() as HttpURLConnection
            con.instanceFollowRedirects = false
            con.setRequestProperty("User-Agent", "ListaCompras-Android")
            val cod = con.responseCode
            if (cod in 300..399 && saltos++ < 5) { url = con.getHeaderField("Location"); continue }
            if (cod != 200) throw ErroApp("Download falhou ($cod)")
            break
        }
        val total = con.contentLengthLong
        con.inputStream.use { ent ->
            arq.outputStream().use { sai ->
                val buf = ByteArray(64 * 1024)
                var lido = 0L
                while (true) {
                    val n = ent.read(buf)
                    if (n < 0) break
                    sai.write(buf, 0, n); lido += n
                    if (total > 0) progresso(lido.toFloat() / total)
                }
            }
        }
        if (total > 0 && arq.length() != total) throw ErroApp("Download incompleto. Tente de novo.")
        pronto.writeText("ok")
        arq
    }

    /** Abre o instalador. Na primeira vez o Android pede para liberar "instalar apps desconhecidos". */
    fun instalar(ctx: Context, arq: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.arquivos", arq)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
