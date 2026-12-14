package br.listacompras.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    companion object {
        /** Convite recebido por link (lista, código), esperando o usuário entrar no app. */
        val convitePendente = MutableStateFlow<Pair<String, String>?>(null)
        const val EXTRA_LISTA = "lista"
        /** Lista para abrir (quando a pessoa toca no aviso de lista nova). */
        val abrirLista = MutableStateFlow<String?>(null)
        /** Muda toda vez que a pessoa volta para o app (para procurar atualização). */
        val voltouAoApp = MutableStateFlow(0L)
    }

    override fun onResume() {
        super.onResume()
        voltouAoApp.value = System.currentTimeMillis()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lerConvite(intent)
        Avisos.agendar(this)
        setContent {
            // Oficial verde, teste laranja: para não confundir os dois apps
            val cores = if (Config.EH_TESTE) lightColorScheme(
                primary = Color(0xFFE67E22), secondary = Color(0xFFD35400),
                primaryContainer = Color(0xFFFFE0B2))
            else lightColorScheme(
                primary = Color(0xFF2E7D32), secondary = Color(0xFF558B2F),
                primaryContainer = Color(0xFFC8E6C9))
            MaterialTheme(colorScheme = cores) { App() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        lerConvite(intent)
    }

    private fun lerConvite(i: Intent?) {
        Config.lerConvite(i?.dataString)?.let { convitePendente.value = it }
        i?.getStringExtra(EXTRA_LISTA)?.let { abrirLista.value = it }
    }
}

sealed class Tela {
    data object Listas : Tela()
    data class Lista(val id: String) : Tela()
    data class Compartilhar(val id: String) : Tela()
    data object Configuracoes : Tela()
}

// =====================================================================================
// Figuras: as que vêm no app (res/drawable/ic_p_<chave>.xml); senão a figura nova enviada
// pelo administrador (PNG); senão a da categoria (fundo redondo verde); senão "outros".

private val cacheIds = HashMap<String, Int>()
private val cacheBitmaps = HashMap<String, android.graphics.Bitmap?>()

private fun idFigura(ctx: Context, chave: String): Int = if (chave.isBlank()) 0 else
    cacheIds.getOrPut(chave) { ctx.resources.getIdentifier("ic_p_$chave", "drawable", ctx.packageName) }

@Composable
fun IconeProduto(nome: String, icone: String, categoria: String, png: String?, tamanho: Dp = 36.dp,
                 modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val proprio = remember(nome, icone) { idFigura(ctx, icone).takeIf { it != 0 } ?: idFigura(ctx, slug(nome)) }
    if (proprio != 0) {
        Image(painterResource(proprio), contentDescription = null, modifier = modifier.size(tamanho)); return
    }
    if (!png.isNullOrBlank()) {
        val bmp = remember(png) {
            cacheBitmaps.getOrPut(png) {
                try { Base64.decode(png, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                catch (_: Exception) { null }
            }
        }
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null, modifier = modifier.size(tamanho)); return
        }
    }
    val cat = remember(categoria) {
        idFigura(ctx, "cat_" + slug(categoria)).takeIf { it != 0 } ?: idFigura(ctx, "cat_outros")
    }
    if (cat != 0) Image(painterResource(cat), contentDescription = null, modifier = modifier.size(tamanho))
    else Spacer(modifier.size(tamanho))
}

// =====================================================================================
// Números e datas

private val ptBR = Locale("pt", "BR")

fun num(s: String): Double? {
    var t = s.trim().replace("R$", "").trim()
    if (t.contains(",")) t = t.replace(".", "").replace(",", ".")
    return if (t.isEmpty()) 0.0 else t.toDoubleOrNull()
}

fun moeda(v: Double): String = "R$ " + String.format(ptBR, "%,.2f", v)
fun valorTxt(v: Double) = if (v == 0.0) "" else String.format(ptBR, "%.2f", v)
fun qtd(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(ptBR, "%.2f", v).trimEnd('0').trimEnd(',')
fun dataTxt(t: com.google.firebase.Timestamp?): String =
    t?.let { SimpleDateFormat("dd/MM/yyyy", ptBR).format(it.toDate()) } ?: ""
fun hojeTxt(): String = SimpleDateFormat("dd/MM", ptBR).format(Date())

// =====================================================================================

@Composable
fun App() {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var uid by remember { mutableStateOf(Nuvem.uid) }
    var tela by remember { mutableStateOf<Tela>(Tela.Listas) }
    var atualizacao by remember { mutableStateOf<Atualizacao?>(null) }
    val convite by MainActivity.convitePendente.collectAsState()

    // Procura atualização ao abrir e sempre que a pessoa volta para o app (no máximo a cada 3 horas).
    // Se achar, já baixa em segundo plano (no Wi-Fi) e só então mostra a janela, pronta para instalar.
    val voltou by MainActivity.voltouAoApp.collectAsState()
    LaunchedEffect(voltou) {
        if (voltou == 0L || atualizacao != null) return@LaunchedEffect
        try { Updater.procurarEBaixar(ctx)?.let { atualizacao = it } } catch (_: Exception) { }
    }

    if (uid.isBlank()) {
        TelaBoasVindas(snack, temConvite = convite != null) { uid = Nuvem.uid }
        atualizacao?.let { a -> DialogoAtualizacao(a) { atualizacao = null } }
        return
    }

    val produtos by remember(uid) { Nuvem.produtos() }.collectAsState(initial = emptyList())
    val listas by remember(uid) { Nuvem.minhasListas() }.collectAsState(initial = emptyList())
    val precos by remember(uid) { Nuvem.meusPrecos() }.collectAsState(initial = emptyMap())
    val porId = remember(produtos) { produtos.associateBy { it.id } }
    val contatos by remember(uid) { Nuvem.contatos() }.collectAsState(initial = null)
    val aviso by remember(uid) { Nuvem.aviso() }.collectAsState(initial = null)
    val novidades by remember(uid) { Nuvem.novidades() }.collectAsState(initial = null)
    val frequentes by remember(uid) { Nuvem.frequentes() }.collectAsState(initial = emptyList())
    val categorias by remember(uid) { Nuvem.categorias() }.collectAsState(initial = null)
    Categorias.ordem = categorias ?: CATEGORIAS_PADRAO
    LaunchedEffect(uid) { Nuvem.registrarUso(ctx) }

    // Guarda as pessoas das minhas listas como contatos, e as listas que já vi (para o aviso de lista nova)
    LaunchedEffect(listas, contatos) {
        val c = contatos ?: return@LaunchedEffect
        Nuvem.lembrarPessoas(listas, c)
        Avisos.lembrar(ctx, listas.map { it.id })
    }

    // Pede (uma vez) para mostrar o aviso "Fulano compartilhou uma lista com você"
    val pedirAviso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(uid) {
        val p = ctx.getSharedPreferences("avisos", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !Avisos.podeAvisar(ctx) && !p.getBoolean("pediu", false)) {
            p.edit().putBoolean("pediu", true).apply()
            pedirAviso.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Tocou no aviso de lista nova
    val abrir by MainActivity.abrirLista.collectAsState()
    LaunchedEffect(abrir) {
        val id = abrir ?: return@LaunchedEffect
        tela = Tela.Lista(id)
        MainActivity.abrirLista.value = null
    }

    // Entrar numa lista pelo link recebido
    var entrando by remember { mutableStateOf(false) }
    LaunchedEffect(convite, uid) {
        val c = convite ?: return@LaunchedEffect
        entrando = true
        try {
            Nuvem.entrarPeloLink(ctx, c.first, c.second)
            tela = Tela.Lista(c.first)
        } catch (e: Exception) {
            snack.showSnackbar(e.message ?: "Não deu para entrar na lista.")
        } finally {
            entrando = false
            MainActivity.convitePendente.value = null
        }
    }

    BackHandler(enabled = tela != Tela.Listas) {
        tela = when (val t = tela) { is Tela.Compartilhar -> Tela.Lista(t.id); else -> Tela.Listas }
    }

    when (val t = tela) {
        Tela.Listas -> TelaListas(listas, contatos ?: emptyList(), aviso, novidades, snack) { tela = it }
        is Tela.Lista -> key(categorias) { TelaLista(t.id, porId, produtos, precos, frequentes, snack) { tela = it } }
        is Tela.Compartilhar -> TelaCompartilhar(t.id, contatos ?: emptyList(), snack) { tela = Tela.Lista(t.id) }
        Tela.Configuracoes -> TelaConfig(listas, contatos ?: emptyList(), snack,
            procurarAtualizacao = {
                escopo.launch {
                    try {
                        atualizacao = Updater.verificar(forcar = true)
                        if (atualizacao == null) snack.showSnackbar("Você já está na versão mais nova.")
                    } catch (e: Exception) { snack.showSnackbar("Não deu para verificar: ${e.message}") }
                }
            },
            saiu = { uid = ""; tela = Tela.Listas }) { tela = Tela.Listas }
    }

    if (entrando) AlertDialog(onDismissRequest = {}, confirmButton = {},
        title = { Text("Entrando na lista…") }, text = { LinearProgressIndicator(Modifier.fillMaxWidth()) })
    atualizacao?.let { a -> DialogoAtualizacao(a) { atualizacao = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Barra(titulo: String, voltar: (() -> Unit)? = null, acoes: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(if (Config.EH_TESTE) "TESTE • $titulo" else titulo, maxLines = 1) },
        navigationIcon = {
            if (voltar != null) IconButton(onClick = voltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") }
        },
        actions = acoes,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = Color.White, actionIconContentColor = Color.White,
            navigationIconContentColor = Color.White))
}

fun Context.activity(): Activity {
    var c: Context = this
    while (c is android.content.ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    throw IllegalStateException("Sem Activity")
}
