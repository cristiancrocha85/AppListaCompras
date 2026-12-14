package br.listacompras.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/*
 * Aviso "Fulano compartilhou a lista X com você".
 *
 * Sem servidor (plano gratuito do Firebase): de tempos em tempos (a cada ~15 min, quando o
 * Android deixa) o app confere em segundo plano se entrou em alguma lista nova.
 * Só avisa de lista nova; nunca avisa nada sobre compras.
 */
object Avisos {
    private const val CANAL = "listas_novas"
    private const val CANAL_CATALOGO = "catalogo_novo"

    /** Até quando a pessoa já viu os produtos novos (milissegundos). 0 = nunca abriu (não avisa o passado). */
    fun catalogoVisto(ctx: Context): Long {
        val p = prefs(ctx)
        if (!p.contains("catalogoVisto")) p.edit().putLong("catalogoVisto", System.currentTimeMillis()).apply()
        return p.getLong("catalogoVisto", 0L)
    }

    fun marcarCatalogoVisto(ctx: Context, ate: Long) {
        prefs(ctx).edit().putLong("catalogoVisto", ate).putLong("catalogoNotificado", ate).apply()
    }

    private fun avisarCatalogo(ctx: Context, nomes: List<String>) {
        if (!podeAvisar(ctx) || nomes.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CANAL_CATALOGO, "Produtos novos no catálogo", NotificationManager.IMPORTANCE_LOW))
        }
        val abrir = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, 7, abrir, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CANAL_CATALOGO)
            .setSmallIcon(R.drawable.ic_aviso)
            .setContentTitle(if (nomes.size == 1) "Produto novo no catálogo" else "${nomes.size} produtos novos no catálogo")
            .setContentText(resumoNomes(nomes))
            .setStyle(NotificationCompat.BigTextStyle().bigText(nomes.joinToString(", ")))
            .setContentIntent(pi).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(ctx).notify(7, n) } catch (_: SecurityException) { }
    }
    private const val TRABALHO = "procurar_listas_novas"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("avisos", Context.MODE_PRIVATE)

    /** Listas que eu já conheço (para não avisar de novo). */
    fun lembrar(ctx: Context, ids: Collection<String>) {
        val atuais = prefs(ctx).getStringSet("conhecidas", null)
        val novo = (atuais ?: emptySet()) + ids
        if (atuais == null || novo.size != atuais.size) prefs(ctx).edit().putStringSet("conhecidas", novo).apply()
    }

    fun agendar(ctx: Context) {
        val pedido = PeriodicWorkRequestBuilder<Procurar>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(TRABALHO, ExistingPeriodicWorkPolicy.KEEP, pedido)
    }

    fun podeAvisar(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun criarCanal(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CANAL, "Listas compartilhadas comigo",
                NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Avisa quando alguém coloca você numa lista"
            })
        }
    }

    fun avisar(ctx: Context, listaId: String, quem: String, nomeLista: String) {
        if (!podeAvisar(ctx)) return
        criarCanal(ctx)
        val abrir = Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_LISTA, listaId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, listaId.hashCode(), abrir,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_aviso)
            .setContentTitle("Lista nova: $nomeLista")
            .setContentText("$quem compartilhou a lista \"$nomeLista\" com você")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(listaId.hashCode(), n) } catch (_: SecurityException) { }
    }

    class Procurar(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): Result {
            val eu = Firebase.auth.currentUser?.uid ?: return Result.success()
            return try {
                val docs = Firebase.firestore.collection("listas").whereArrayContains("membros", eu)
                    .get(Source.SERVER).await().documents
                val conhecidas = prefs(applicationContext).getStringSet("conhecidas", null)
                if (conhecidas != null) {   // na primeira vez só guarda, não avisa
                    docs.map { it.paraLista() }
                        .filter { it.id !in conhecidas && it.dono != eu && it.aberta }
                        .forEach { avisar(applicationContext, it.id, it.nomeDe(it.dono), it.nome) }
                }
                lembrar(applicationContext, docs.map { it.id })
                // produtos novos no catálogo: lê só um documento (config/catalogo)
                val visto = catalogoVisto(applicationContext)
                val notificado = maxOf(visto, prefs(applicationContext).getLong("catalogoNotificado", 0L))
                val nov = Firebase.firestore.collection("config").document("catalogo").get(Source.SERVER).await()
                if (nov.exists()) {
                    val n = nov.paraNovidades()
                    if (n.em > notificado) {
                        avisarCatalogo(applicationContext, n.depoisDe(visto))
                        prefs(applicationContext).edit().putLong("catalogoNotificado", n.em).apply()
                    }
                }
                Result.success()
            } catch (_: Exception) {
                Result.retry()
            }
        }
    }
}
