package br.listacompras.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/*
 * Acesso ao OneDrive pelo Microsoft Graph.
 * Login por "código de dispositivo": o app mostra um código, você abre
 * microsoft.com/devicelogin, digita o código e entra com a conta Microsoft.
 * Não precisa de biblioteca extra nem de configurar assinatura do APK na Microsoft.
 */

class ErroOneDrive(msg: String, val codigo: Int = 0) : IOException(msg)

data class CodigoLogin(val codigoUsuario: String, val codigoDispositivo: String,
                       val url: String, val intervalo: Int, val expiraEm: Int)

class OneDrive(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("onedrive", Context.MODE_PRIVATE)

    var clientId: String
        get() = prefs.getString("client_id", Config.CLIENT_ID_PADRAO) ?: ""
        set(v) = prefs.edit().putString("client_id", v.trim()).apply()
    var tenant: String
        get() = prefs.getString("tenant", "consumers") ?: "consumers"
        set(v) = prefs.edit().putString("tenant", v.trim()).apply()
    var pasta: String
        get() = prefs.getString("pasta", BuildConfig.PASTA_PADRAO) ?: BuildConfig.PASTA_PADRAO
        set(v) = prefs.edit().putString("pasta", v.trim().trim('/')).remove("drive_id").remove("item_id").apply()

    val conectado get() = prefs.getString("refresh", null) != null
    val conta get() = prefs.getString("conta", "") ?: ""

    private val escopo = "Files.ReadWrite.All User.Read offline_access"
    private val login get() = "https://login.microsoftonline.com/$tenant/oauth2/v2.0"

    // ---------------- login ----------------
    fun iniciarLogin(): CodigoLogin {
        if (clientId.isBlank()) throw ErroOneDrive("Falta o Client ID (veja o LEIAME, parte do Azure).")
        val r = post("$login/devicecode", mapOf("client_id" to clientId, "scope" to escopo))
        return CodigoLogin(r.getString("user_code"), r.getString("device_code"),
            r.optString("verification_uri", "https://microsoft.com/devicelogin"),
            r.optInt("interval", 5), r.optInt("expires_in", 900))
    }

    /** Fica perguntando à Microsoft até a pessoa terminar o login no navegador. */
    suspend fun aguardarLogin(c: CodigoLogin) = withContext(Dispatchers.IO) {
        var intervalo = c.intervalo
        val limite = System.currentTimeMillis() + c.expiraEm * 1000L
        while (System.currentTimeMillis() < limite) {
            delay(intervalo * 1000L)
            try {
                salvarTokens(post("$login/token", mapOf(
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    "client_id" to clientId, "device_code" to c.codigoDispositivo)))
                val eu = graphJson("GET", "/me")
                val email = eu.optString("userPrincipalName").ifEmpty { eu.optString("mail") }
                prefs.edit().putString("conta", email.lowercase())
                    .putString("nome", eu.optString("displayName")).apply()
                return@withContext
            } catch (e: ErroOneDrive) {
                when {
                    e.message?.contains("authorization_pending") == true -> Unit
                    e.message?.contains("slow_down") == true -> intervalo += 5
                    else -> throw e
                }
            }
        }
        throw ErroOneDrive("O código expirou. Tente de novo.")
    }

    fun nomeConta(): String = prefs.getString("nome", "") ?: ""

    fun sair() = prefs.edit().remove("refresh").remove("access").remove("expira")
        .remove("conta").remove("nome").remove("drive_id").remove("item_id").apply()

    private fun salvarTokens(r: JSONObject) {
        prefs.edit().putString("access", r.getString("access_token"))
            .putString("refresh", r.optString("refresh_token", prefs.getString("refresh", null)))
            .putLong("expira", System.currentTimeMillis() + (r.optLong("expires_in", 3600) - 120) * 1000)
            .apply()
    }

    private fun token(forcar: Boolean = false): String {
        val atual = prefs.getString("access", null)
        if (!forcar && atual != null && System.currentTimeMillis() < prefs.getLong("expira", 0)) return atual
        val refresh = prefs.getString("refresh", null)
            ?: throw ErroOneDrive("Entre com a conta Microsoft em Configurações.", 401)
        salvarTokens(post("$login/token", mapOf("grant_type" to "refresh_token",
            "client_id" to clientId, "refresh_token" to refresh, "scope" to escopo)))
        return prefs.getString("access", "")!!
    }

    // ---------------- HTTP ----------------
    private fun post(url: String, campos: Map<String, String>): JSONObject {
        val corpo = campos.entries.joinToString("&") {
            it.key + "=" + URLEncoder.encode(it.value, "UTF-8")
        }.toByteArray()
        val con = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 20000; readTimeout = 30000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        con.outputStream.use { it.write(corpo) }
        val cod = con.responseCode
        val txt = (if (cod < 400) con.inputStream else con.errorStream)?.bufferedReader()?.readText() ?: "{}"
        val json = try { JSONObject(txt) } catch (e: Exception) { JSONObject() }
        if (cod >= 400) throw ErroOneDrive(json.optString("error", "erro $cod") + ": " +
                json.optString("error_description", txt.take(200)), cod)
        return json
    }

    private class Resposta(val codigo: Int, val corpo: ByteArray, val local: String?)

    private fun chamar(metodo: String, url: String, corpo: ByteArray?, tipo: String?,
                       tentarDeNovo: Boolean = true): Resposta {
        val con = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = metodo; connectTimeout = 20000; readTimeout = 60000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer " + token())
            if (corpo != null) {
                doOutput = true
                setRequestProperty("Content-Type", tipo ?: "application/json")
            }
        }
        if (corpo != null) con.outputStream.use { it.write(corpo) }
        val cod = con.responseCode
        if (cod == 401 && tentarDeNovo) {
            token(forcar = true)
            return chamar(metodo, url, corpo, tipo, false)
        }
        val bytes = try {
            (if (cod < 400) con.inputStream else con.errorStream)?.readBytes() ?: ByteArray(0)
        } catch (e: IOException) { ByteArray(0) }
        return Resposta(cod, bytes, con.getHeaderField("Location"))
    }

    private fun graph(metodo: String, caminho: String, corpo: ByteArray? = null, tipo: String? = null): Resposta {
        val url = if (caminho.startsWith("http")) caminho else "https://graph.microsoft.com/v1.0$caminho"
        return chamar(metodo, url, corpo, tipo)
    }

    private fun graphJson(metodo: String, caminho: String, corpo: JSONObject? = null): JSONObject {
        val r = graph(metodo, caminho, corpo?.toString()?.toByteArray())
        val txt = String(r.corpo)
        if (r.codigo >= 400) {
            val msg = try { JSONObject(txt).getJSONObject("error").optString("message") } catch (e: Exception) { txt.take(200) }
            throw ErroOneDrive("OneDrive (${r.codigo}): $msg", r.codigo)
        }
        return if (txt.isBlank()) JSONObject() else JSONObject(txt)
    }

    private fun enc(caminho: String) = caminho.split("/").joinToString("/") {
        URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }

    // ---------------- pasta do grupo ----------------
    /** Acha a pasta do grupo. Funciona tanto para a pasta do dono quanto para um atalho
     *  ("Adicionar atalho a Meus arquivos") de uma pasta compartilhada com você. */
    private fun raiz(): String {
        val d = prefs.getString("drive_id", null)
        val i = prefs.getString("item_id", null)
        if (d != null && i != null) return "/drives/$d/items/$i"
        val item = try {
            graphJson("GET", "/me/drive/root:/${enc(pasta)}")
        } catch (e: ErroOneDrive) {
            if (e.codigo == 404) throw ErroOneDrive(
                "Pasta \"$pasta\" não encontrada no seu OneDrive. Se ela foi compartilhada com você, " +
                "abra o OneDrive e use \"Adicionar atalho a Meus arquivos\".", 404)
            throw e
        }
        val remoto = item.optJSONObject("remoteItem")
        val driveId: String
        val itemId: String
        if (remoto != null) {
            driveId = remoto.getJSONObject("parentReference").getString("driveId")
            itemId = remoto.getString("id")
        } else {
            driveId = item.getJSONObject("parentReference").getString("driveId")
            itemId = item.getString("id")
        }
        prefs.edit().putString("drive_id", driveId).putString("item_id", itemId).apply()
        return "/drives/$driveId/items/$itemId"
    }

    fun pastaExiste(): Boolean = try { raiz(); true } catch (e: ErroOneDrive) {
        if (e.codigo == 404) false else throw e
    }

    /** Cria a pasta e o grupo.json (quando o grupo nasce pelo celular). */
    fun criarGrupo(nome: String, criadoPor: String) {
        val dados = JSONObject().put("nome", nome).put("protocolo", 1).put("ambiente", Config.AMBIENTE)
            .put("criado_em", System.currentTimeMillis()).put("criado_por", criadoPor)
        val r = graph("PUT", "/me/drive/root:/${enc(pasta)}/grupo.json:/content",
            dados.toString().toByteArray(), "application/json")
        if (r.codigo >= 400) throw ErroOneDrive("Não deu para criar a pasta (${r.codigo})", r.codigo)
        prefs.edit().remove("drive_id").remove("item_id").apply()
    }

    fun grupo(): JSONObject? = baixar("grupo.json")?.let { JSONObject(String(it)) }

    /** Nomes dos itens de uma subpasta (ex.: "ops"). Lista vazia se não existir. */
    fun listar(sub: String): List<Pair<String, Boolean>> {
        val saida = mutableListOf<Pair<String, Boolean>>()
        var url: String? = "${raiz()}:/${enc(sub)}:/children?\$select=name,folder&\$top=999"
        while (url != null) {
            val r = try { graphJson("GET", url) } catch (e: ErroOneDrive) {
                if (e.codigo == 404) return saida else throw e
            }
            val v = r.getJSONArray("value")
            for (k in 0 until v.length()) {
                val o = v.getJSONObject(k)
                saida.add(o.getString("name") to o.has("folder"))
            }
            url = r.optString("@odata.nextLink").ifEmpty { null }
        }
        return saida
    }

    fun baixar(sub: String): ByteArray? {
        val r = graph("GET", "${raiz()}:/${enc(sub)}:/content")
        return when {
            r.codigo == 404 -> null
            r.codigo in 300..399 && r.local != null -> {
                // link pré-autorizado: baixa sem o token
                val con = URL(r.local).openConnection() as HttpURLConnection
                con.connectTimeout = 20000; con.readTimeout = 60000
                if (con.responseCode >= 400) throw ErroOneDrive("Falha ao baixar $sub", con.responseCode)
                con.inputStream.use { it.readBytes() }
            }
            r.codigo >= 400 -> throw ErroOneDrive("Falha ao baixar $sub (${r.codigo})", r.codigo)
            else -> r.corpo
        }
    }

    fun enviar(sub: String, dados: ByteArray) {
        var r = graph("PUT", "${raiz()}:/${enc(sub)}:/content", dados, "application/json")
        if (r.codigo == 404 || r.codigo == 409) {
            criarPastas(sub.substringBeforeLast("/"))
            r = graph("PUT", "${raiz()}:/${enc(sub)}:/content", dados, "application/json")
        }
        if (r.codigo >= 400) throw ErroOneDrive("Falha ao enviar $sub (${r.codigo})", r.codigo)
    }

    private fun criarPastas(caminho: String) {
        var pai = ""
        for (nome in caminho.split("/").filter { it.isNotEmpty() }) {
            val base = if (pai.isEmpty()) raiz() else "${raiz()}:/${enc(pai)}:"
            val corpo = JSONObject().put("name", nome).put("folder", JSONObject())
                .put("@microsoft.graph.conflictBehavior", "fail")
            val r = graph("POST", "$base/children", corpo.toString().toByteArray())
            if (r.codigo >= 400 && r.codigo != 409) throw ErroOneDrive("Falha ao criar pasta $nome (${r.codigo})", r.codigo)
            pai = if (pai.isEmpty()) nome else "$pai/$nome"
        }
    }

    /** Link de edição da pasta do grupo, para mandar no convite. */
    fun linkConvite(): String {
        val corpo = JSONObject().put("type", "edit").put("scope", "anonymous")
        val r = graphJson("POST", "${raiz()}/createLink", corpo)
        return r.getJSONObject("link").getString("webUrl")
    }
}
