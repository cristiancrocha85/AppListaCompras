package br.listacompras.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object Config {
    /** Repositório do GitHub com as versões (Releases). */
    const val GITHUB_REPO = "cristiancrocha85/AppListaCompras"

    /** Client ID do app registrado no Azure (pode deixar vazio e preencher no app, em Configurações). */
    const val CLIENT_ID_PADRAO = ""

    /** "oficial" ou "teste" (vem do build.gradle.kts). Os dois nunca se misturam. */
    const val AMBIENTE = BuildConfig.AMBIENTE
    val EH_TESTE get() = AMBIENTE == "teste"
    fun textoAmbiente(a: String = AMBIENTE) = if (a == "teste") "TESTE" else "Oficial"
    fun pastaDoAmbiente(a: String = AMBIENTE) = if (a == "teste") "ListaCompras-Teste" else "ListaCompras"

    /** Ambiente gravado no grupo.json. Grupos antigos, sem o campo, eram todos oficiais. */
    fun ambienteDoGrupo(g: JSONObject?) = g?.optString("ambiente")?.ifEmpty { null } ?: "oficial"

    /** Erro se a pasta do grupo for do outro ambiente. */
    fun conferirAmbiente(g: JSONObject?) {
        if (g != null && ambienteDoGrupo(g) != AMBIENTE) throw ErroOneDrive(
            "Esta pasta é do ambiente ${textoAmbiente(ambienteDoGrupo(g))} e este app é o " +
            "${textoAmbiente()}. Use a pasta ${pastaDoAmbiente()} em Configurações.")
    }
}

data class Evento(val listaId: String, val por: String)

/*
 * Mesmo protocolo do PC (listacompras/sync.py e docs/PROTOCOLO.md):
 *   ops/<aparelho>/00000001.json ... cada aparelho só escreve na própria pasta.
 */
object Sync {
    private val trava = Mutex()
    private val ARQ = Regex("""^(\d{8})\.json$""")

    /** Contador que as telas observam para se redesenhar quando o banco muda. */
    val versao = MutableStateFlow(0)
    val status = MutableStateFlow("")
    /** Contador de alterações feitas neste celular (dispara o envio logo em seguida). */
    val locais = MutableStateFlow(0)
    fun avisarMudanca() { versao.value = versao.value + 1 }
    fun mudancaLocal() { locais.value = locais.value + 1; avisarMudanca() }

    suspend fun sincronizar(ctx: Context): List<Evento> = withContext(Dispatchers.IO) {
        trava.withLock {
            val db = Db.get(ctx)
            val od = OneDrive(ctx)
            if (!od.conectado) throw ErroOneDrive("Entre com a conta Microsoft em Configurações.")
            if (db.meuEmail.isEmpty()) db.setConfig("meu_email", od.conta)
            Config.conferirAmbiente(od.grupo())
            enviar(db, od)
            val eventos = receber(db, od)
            db.setConfig("ultima_sync", System.currentTimeMillis().toString())
            avisarMudanca()
            eventos
        }
    }

    private fun seqs(nomes: List<Pair<String, Boolean>>) =
        nomes.mapNotNull { ARQ.find(it.first)?.groupValues?.get(1)?.toInt() }.sorted()

    private fun enviar(db: Db, od: OneDrive) {
        val pend = db.pendentes()
        if (pend.isEmpty()) return
        val minha = "ops/${db.devId}"
        val existentes = seqs(od.listar(minha))
        val prox = maxOf(db.config("meu_seq", "0")!!.toInt(), existentes.lastOrNull() ?: 0) + 1
        val lote = JSONObject().put("dev", db.devId).put("por", db.meuNome).put("seq", prox)
            .put("criado_em", System.currentTimeMillis())
            .put("ops", JSONArray().apply { pend.forEach { put(it.second.json()) } })
        od.enviar("$minha/%08d.json".format(prox), lote.toString().toByteArray())
        db.setConfig("meu_seq", prox.toString())
        db.removerPendentes(pend.last().first)
    }

    private fun receber(db: Db, od: OneDrive): List<Evento> {
        val eventos = mutableListOf<Evento>()
        for ((dev, ehPasta) in od.listar("ops")) {
            if (!ehPasta || dev == db.devId) continue
            var ultimo = db.ultimoAplicado(dev)
            for (seq in seqs(od.listar("ops/$dev"))) {
                if (seq <= ultimo) continue
                val lote = try {
                    JSONObject(String(od.baixar("ops/$dev/%08d.json".format(seq)) ?: break))
                } catch (e: org.json.JSONException) { break } // ainda subindo: tenta depois
                val ops = lote.optJSONArray("ops") ?: JSONArray()
                for (k in 0 until ops.length()) {
                    val op = Op.de(ops.getJSONObject(k))
                    val mudou = db.aplicarOp(op)
                    if (op.tab == "listas" && mudou["situacao"] == "concluida") eventos.add(Evento(op.id, op.por))
                }
                db.setUltimoAplicado(dev, seq)
                ultimo = seq
            }
        }
        return eventos
    }

    fun agendar(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

/** Sincroniza em segundo plano a cada ~15 min (mínimo do Android). Não mostra notificações. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        Sync.sincronizar(applicationContext)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}

fun moeda(v: Double): String = "R$ " + String.format(java.util.Locale("pt", "BR"), "%,.2f", v)
fun qtd(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else v.toString().replace(".", ",")
