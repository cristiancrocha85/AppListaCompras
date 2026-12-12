package br.listacompras.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sync.agendar(this)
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
}

sealed class Tela {
    data object Listas : Tela()
    data class Lista(val id: String) : Tela()
    data object Compartilhar : Tela()
    data object Configuracoes : Tela()
}

// Ícones gerados de icones/*.svg (res/drawable/ic_p_<chave>.xml). Produto sem ícone
// próprio usa o da categoria (com fundo redondo verde); sem categoria, "outros".
fun slug(txt: String?): String = java.text.Normalizer.normalize(txt ?: "", java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

private val cacheIcones = HashMap<String, Int>()

fun iconeId(ctx: Context, nome: String, categoria: String?): Int {
    val chave = "$nome|$categoria"
    return cacheIcones.getOrPut(chave) {
        listOf(slug(nome), "cat_" + slug(categoria), "cat_outros").firstNotNullOfOrNull { c ->
            if (c.isEmpty() || c == "cat_") null
            else ctx.resources.getIdentifier("ic_p_$c", "drawable", ctx.packageName).takeIf { it != 0 }
        } ?: 0
    }
}

@Composable
fun IconeProduto(nome: String, categoria: String?, tamanho: Dp = 36.dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val id = remember(nome, categoria) { iconeId(ctx, nome, categoria) }
    if (id != 0) Image(painterResource(id), contentDescription = null, modifier = modifier.size(tamanho))
    else Spacer(modifier.size(tamanho))
}

// Catálogo inicial: os 61 produtos com figura própria (mesma lista do PC, listacompras/db.py).
private val PRODUTOS_INICIAIS = listOf(
    Triple("Arroz", "Mercearia", "kg"), Triple("Feijão", "Mercearia", "kg"),
    Triple("Café", "Mercearia", "pct"), Triple("Açúcar", "Mercearia", "kg"),
    Triple("Sal", "Mercearia", "kg"), Triple("Óleo", "Mercearia", "un"),
    Triple("Macarrão", "Mercearia", "pct"), Triple("Farinha de trigo", "Mercearia", "kg"),
    Triple("Molho de tomate", "Mercearia", "un"), Triple("Biscoito", "Mercearia", "pct"),
    Triple("Chocolate", "Mercearia", "un"), Triple("Cápsula de café", "Mercearia", "cx"),
    Triple("Banana", "Hortifrúti", "kg"), Triple("Maçã", "Hortifrúti", "kg"),
    Triple("Laranja", "Hortifrúti", "kg"), Triple("Limão", "Hortifrúti", "kg"),
    Triple("Uva", "Hortifrúti", "kg"), Triple("Melancia", "Hortifrúti", "un"),
    Triple("Abacaxi", "Hortifrúti", "un"), Triple("Morango", "Hortifrúti", "cx"),
    Triple("Tomate", "Hortifrúti", "kg"), Triple("Alface", "Hortifrúti", "un"),
    Triple("Cebola", "Hortifrúti", "kg"), Triple("Alho", "Hortifrúti", "un"),
    Triple("Batata", "Hortifrúti", "kg"), Triple("Cenoura", "Hortifrúti", "kg"),
    Triple("Brócolis", "Hortifrúti", "un"), Triple("Pimentão", "Hortifrúti", "kg"),
    Triple("Pepino", "Hortifrúti", "kg"), Triple("Leite", "Laticínios", "L"),
    Triple("Ovos", "Laticínios", "dz"), Triple("Queijo", "Laticínios", "kg"),
    Triple("Iogurte", "Laticínios", "un"), Triple("Manteiga", "Laticínios", "un"),
    Triple("Margarina", "Laticínios", "un"), Triple("Presunto", "Laticínios", "kg"),
    Triple("Carne", "Carnes", "kg"), Triple("Frango", "Carnes", "kg"),
    Triple("Linguiça", "Carnes", "kg"), Triple("Peixe", "Carnes", "kg"),
    Triple("Água", "Bebidas", "un"), Triple("Refrigerante", "Bebidas", "un"),
    Triple("Suco", "Bebidas", "un"), Triple("Cerveja", "Bebidas", "un"),
    Triple("Pão", "Padaria", "un"), Triple("Sorvete", "Congelados", "un"),
    Triple("Sabonete", "Higiene", "un"), Triple("Shampoo", "Higiene", "un"),
    Triple("Papel higiênico", "Higiene", "pct"), Triple("Pasta de dente", "Higiene", "un"),
    Triple("Desodorante", "Higiene", "un"), Triple("Escova de dente", "Higiene", "un"),
    Triple("Fralda", "Higiene", "pct"), Triple("Detergente", "Limpeza", "un"),
    Triple("Sabão em pó", "Limpeza", "un"), Triple("Água sanitária", "Limpeza", "un"),
    Triple("Esponja", "Limpeza", "un"), Triple("Amaciante", "Limpeza", "un"),
    Triple("Papel toalha", "Limpeza", "pct"), Triple("Saco de lixo", "Limpeza", "pct"),
    Triple("Ração", "Pet", "kg"))

fun num(s: String): Double? {
    var t = s.trim().replace("R$", "").trim()
    if (t.contains(",")) t = t.replace(".", "").replace(",", ".")
    return if (t.isEmpty()) 0.0 else t.toDoubleOrNull()
}

fun valorTxt(v: Double) = if (v == 0.0) "" else String.format(Locale("pt", "BR"), "%.2f", v)
fun dataTxt(ms: Long?) = if (ms == null || ms == 0L) "" else
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(ms))

// =====================================================================================

@Composable
fun App() {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    val od = remember { OneDrive(ctx) }
    val escopo = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val local by Sync.locais.collectAsState()
    var tela by remember { mutableStateOf<Tela>(if (od.conectado) Tela.Listas else Tela.Configuracoes) }
    var atualizacao by remember { mutableStateOf<Atualizacao?>(null) }
    var sincronizando by remember { mutableStateOf(false) }

    val sincronizar: (Boolean) -> Unit = { avisar ->
        escopo.launch {
            if (!od.conectado) {
                if (avisar) snack.showSnackbar("Entre com a conta Microsoft em Configurações.")
                return@launch
            }
            sincronizando = true
            try {
                Sync.sincronizar(ctx)
                if (avisar) snack.showSnackbar("Sincronizado")
            } catch (e: Exception) {
                if (avisar) snack.showSnackbar(e.message ?: "Erro ao sincronizar")
            } finally {
                sincronizando = false
            }
        }
    }

    // sincroniza ao abrir e a cada minuto com o app aberto
    LaunchedEffect(Unit) {
        while (true) { sincronizar(false); delay(60_000) }
    }
    // envia logo depois de uma alteração (espera 2 s para juntar várias)
    LaunchedEffect(local) {
        if (local > 0) { delay(2000); sincronizar(false) }
    }
    LaunchedEffect(Unit) {
        try { atualizacao = Updater.verificar() } catch (_: Exception) { }
    }

    BackHandler(enabled = tela != Tela.Listas) { tela = Tela.Listas }

    run {
        when (val t = tela) {
            Tela.Listas -> TelaListas(db, snack, sincronizando, { sincronizar(true) }) { tela = it }
            is Tela.Lista -> TelaLista(db, t.id, snack) { tela = it }
            Tela.Compartilhar -> TelaCompartilhar(db, od, snack) { tela = Tela.Listas }
            Tela.Configuracoes -> TelaConfig(db, od, snack, { sincronizar(true) },
                { escopo.launch {
                    try {
                        atualizacao = Updater.verificar()
                        if (atualizacao == null) snack.showSnackbar("Você já está na versão mais nova.")
                    } catch (e: Exception) { snack.showSnackbar("Não deu para verificar: ${e.message}") }
                } }
            ) { tela = Tela.Listas }
        }
    }

    atualizacao?.let { a -> DialogoAtualizacao(a) { atualizacao = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Barra(titulo: String, voltar: (() -> Unit)? = null, acoes: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(if (Config.EH_TESTE) "TESTE • $titulo" else titulo, maxLines = 1) },
        navigationIcon = {
            if (voltar != null) IconButton(onClick = voltar) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar")
            }
        },
        actions = acoes,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = Color.White, actionIconContentColor = Color.White,
            navigationIconContentColor = Color.White))
}

// =====================================================================================
// Minhas listas

@Composable
fun TelaListas(db: Db, snack: SnackbarHostState, sincronizando: Boolean, sincronizar: () -> Unit,
               ir: (Tela) -> Unit) {
    val v by Sync.versao.collectAsState()
    val listas = remember(v) { db.listas() }
    var novaLista by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            Barra("Minhas listas") {
                if (sincronizando) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                else IconButton(onClick = sincronizar) { Icon(Icons.Default.Refresh, "Sincronizar") }
                IconButton(onClick = { ir(Tela.Compartilhar) }) { Icon(Icons.Default.Share, "Compartilhar") }
                IconButton(onClick = { ir(Tela.Configuracoes) }) { Icon(Icons.Default.Settings, "Configurações") }
            }
        },
        floatingActionButton = {
            if (db.pode("editar")) ExtendedFloatingActionButton(
                onClick = { novaLista = true }, icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Nova lista") })
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        if (listas.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhuma lista ainda.", color = Color.Gray)
            }
        }
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 90.dp)) {
            items(listas, key = { it.id }) { l ->
                val t = db.totais(l.id)
                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { ir(Tela.Lista(l.id)) },
                    colors = CardDefaults.cardColors(containerColor =
                        if (l.concluida) Color(0xFFF1F1F1) else MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(l.nome, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(if (l.concluida) "Concluída por ${l.finalizadaPor} em ${dataTxt(l.finalizadaEm)}"
                             else "Aberta • criada por ${l.criadaPor}", fontSize = 13.sp, color = Color.DarkGray)
                        Text("${t.n} ${if (t.n == 1) "item" else "itens"} • total ${moeda(t.total)}", fontSize = 13.sp)
                    }
                }
            }
        }
    }
    if (novaLista) DialogoTexto("Nova lista", "Nome da lista",
        "Mercado " + SimpleDateFormat("dd/MM", Locale("pt", "BR")).format(Date()),
        { novaLista = false }) { nome ->
        novaLista = false
        ir(Tela.Lista(db.criarLista(nome)))
    }
}

// =====================================================================================
// Lista de compras

@Composable
fun TelaLista(db: Db, id: String, snack: SnackbarHostState, ir: (Tela) -> Unit) {
    val v by Sync.versao.collectAsState()
    val lista = remember(v) { db.lista(id) }
    if (lista == null) { LaunchedEffect(Unit) { ir(Tela.Listas) }; return }
    val itens = remember(v) { db.itens(id) }
    val t = remember(v) { db.totais(id) }
    val podeMarcar = db.pode("marcar") && !lista.concluida
    val podeEditar = db.pode("editar")
    var adicionar by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<Item?>(null) }
    var confirmarFim by remember { mutableStateOf(false) }
    var confirmarExcluir by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Barra(lista.nome, { ir(Tela.Listas) }) {
                if (podeEditar) IconButton(onClick = { confirmarExcluir = true }) { Icon(Icons.Default.Delete, "Excluir lista") }
            }
        },
        floatingActionButton = {
            if (podeEditar && !lista.concluida) FloatingActionButton(onClick = { adicionar = true }) {
                Icon(Icons.Default.Add, "Adicionar item")
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${t.n} ${if (t.n == 1) "item" else "itens"} • soma das qtds: ${qtd(t.qtd)}", fontSize = 13.sp)
                        Text("Total ${moeda(t.total)}", fontWeight = FontWeight.Bold)
                    }
                    if (lista.concluida) {
                        Text("Concluída por ${lista.finalizadaPor} em ${dataTxt(lista.finalizadaEm)} • comprado ${moeda(t.comprado)}",
                            fontSize = 13.sp, color = Color.DarkGray, modifier = Modifier.padding(top = 4.dp))
                        if (podeEditar) Row(Modifier.padding(top = 6.dp)) {
                            Button(onClick = { ir(Tela.Lista(db.novaListaComFaltantes(id))) }) { Text("Nova lista com o que faltou") }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = { db.reabrir(id) }) { Text("Reabrir") }
                        }
                    } else if (podeMarcar) {
                        Button(onClick = { confirmarFim = true }, Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text("Finalizar compra")
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
            items(itens, key = { it.id }) { it2 ->
                Row(Modifier.fillMaxWidth().clickable(enabled = podeMarcar || podeEditar) { editando = it2 }
                    .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = it2.comprado, enabled = podeMarcar, onCheckedChange = { c -> db.marcar(it2, c) })
                    IconeProduto(it2.nome, it2.categoria, 36.dp, Modifier.padding(end = 10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(it2.nome, fontSize = 16.sp,
                            textDecoration = if (it2.comprado) TextDecoration.LineThrough else null,
                            color = if (it2.comprado) Color.Gray else Color.Unspecified)
                        val extra = listOfNotNull(it2.nota.ifEmpty { null },
                            it2.compradoPor?.let { p -> if (it2.comprado) "por $p" else null }).joinToString(" • ")
                        if (extra.isNotEmpty()) Text(extra, fontSize = 12.sp, color = Color.Gray)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${qtd(it2.quantidade)} ${it2.unidade} × ${moeda(it2.valorUnit)}", fontSize = 12.sp, color = Color.DarkGray)
                        Text(moeda(it2.subtotal), fontWeight = FontWeight.SemiBold)
                    }
                }
                HorizontalDivider()
            }
        }
    }

    if (adicionar) DialogoAdicionar(db, { adicionar = false }) { p, q, v ->
        db.adicionarItem(id, p, q, v)
    }
    editando?.let { item ->
        DialogoItem(item, podeEditar, podeMarcar, { editando = null },
            salvar = { q, v, nota ->
                editando = null
                val campos = mutableListOf<Pair<String, Any?>>()
                if (podeEditar && q != item.quantidade) campos += "quantidade" to q
                if (v != item.valorUnit) campos += "valor_unit" to v
                if (nota != item.nota) campos += "nota" to nota
                if (campos.isNotEmpty()) db.gravar("itens", item.id, *campos.toTypedArray())
            },
            remover = { editando = null; db.excluir("itens", item.id) })
    }
    if (confirmarFim) Confirmar("Finalizar compra",
        "Os itens não marcados ficam como \"não comprado\" e o dono recebe um aviso.",
        { confirmarFim = false }) { confirmarFim = false; db.finalizar(id) }
    if (confirmarExcluir) Confirmar("Excluir lista", "Excluir \"${lista.nome}\" para todo o grupo?",
        { confirmarExcluir = false }) { confirmarExcluir = false; db.excluir("listas", id); ir(Tela.Listas) }
}

@Composable
fun DialogoAdicionar(db: Db, fechar: () -> Unit, adicionar: (Produto, Double, Double) -> Unit) {
    var busca by remember { mutableStateOf("") }
    var escolhido by remember { mutableStateOf<Produto?>(null) }
    var q by remember { mutableStateOf("1") }
    var v by remember { mutableStateOf("") }
    val achados = remember(busca) { db.produtos(busca.trim()).take(8) }
    AlertDialog(onDismissRequest = fechar,
        title = { Text("Adicionar item") },
        text = {
            Column {
                val p = escolhido
                if (p == null) {
                    OutlinedTextField(busca, { busca = it }, label = { Text("Buscar produto") }, singleLine = true)
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        achados.forEach { pr ->
                            Row(Modifier.fillMaxWidth().clickable {
                                escolhido = pr; v = valorTxt(pr.precoRef)
                            }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconeProduto(pr.nome, pr.categoria, 32.dp, Modifier.padding(end = 10.dp))
                                Text(pr.nome, fontSize = 16.sp)
                            }
                        }
                        if (busca.isNotBlank() && achados.none { it.nome.equals(busca.trim(), true) }) {
                            Text("+ Cadastrar \"${busca.trim()}\"", Modifier.fillMaxWidth().clickable {
                                val nid = db.salvarProduto(null, busca.trim(), "Outros", "un", 0.0)
                                escolhido = db.produtos(busca.trim()).firstOrNull { it.id == nid }
                            }.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeProduto(p.nome, p.categoria, 48.dp, Modifier.padding(end = 10.dp))
                        Text(p.nome, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    OutlinedTextField(q, { q = it }, label = { Text("Quantidade (${p.unidade})") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(v, { v = it }, label = { Text("Valor unitário (R$)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        },
        confirmButton = {
            val p = escolhido
            if (p != null) TextButton(onClick = {
                adicionar(p, (num(q) ?: 1.0).takeIf { it > 0 } ?: 1.0, num(v) ?: 0.0)
                escolhido = null; busca = ""; q = "1"; v = ""   // continua aberto para o próximo
            }) { Text("Adicionar") }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Fechar") } })
}

@Composable
fun DialogoItem(item: Item, podeEditar: Boolean, podeMarcar: Boolean, fechar: () -> Unit,
                salvar: (Double, Double, String) -> Unit, remover: () -> Unit) {
    var q by remember { mutableStateOf(qtd(item.quantidade)) }
    var v by remember { mutableStateOf(valorTxt(item.valorUnit)) }
    var nota by remember { mutableStateOf(item.nota) }
    AlertDialog(onDismissRequest = fechar,
        title = { Text(item.nome) },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, label = { Text("Quantidade (${item.unidade})") }, enabled = podeEditar,
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(v, { v = it }, label = { Text("Valor unitário (R$)") }, singleLine = true,
                    enabled = podeEditar || podeMarcar, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(nota, { nota = it }, label = { Text("Nota") }, enabled = podeEditar || podeMarcar)
                if (podeEditar) TextButton(onClick = remover) { Text("Remover item", color = Color(0xFFC62828)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { salvar(num(q) ?: item.quantidade, num(v) ?: item.valorUnit, nota.trim()) }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Cancelar") } })
}

// =====================================================================================
// Compartilhar

@Composable
fun TelaCompartilhar(db: Db, od: OneDrive, snack: SnackbarHostState, voltar: () -> Unit) {
    val v by Sync.versao.collectAsState()
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    val membros = remember(v) { db.membros() }
    val souDono = db.pode("dono")
    var editar by remember { mutableStateOf<Membro?>(null) }
    var novo by remember { mutableStateOf(false) }
    var gerando by remember { mutableStateOf(false) }

    Scaffold(topBar = { Barra("Compartilhar", voltar) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("Sua permissão: ${Permissao.texto[db.minhaPermissao()]}", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (souDono) {
                Text("Convidar alguém", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Gera um link da pasta do grupo no OneDrive. A pessoa abre o link, entra com a conta " +
                        "Microsoft dela e toca em \"Adicionar atalho a Meus arquivos\". Depois instala o app " +
                        "e entra com a mesma conta.", fontSize = 13.sp)
                Button(enabled = !gerando, modifier = Modifier.padding(vertical = 8.dp), onClick = {
                    gerando = true
                    escopo.launch {
                        try {
                            val link = withContext(Dispatchers.IO) { od.linkConvite() }
                            val apk = "https://github.com/${Config.GITHUB_REPO}/releases/latest"
                            val txt = "Entre no grupo da Lista de Compras:\n\n1) Abra a pasta: $link\n" +
                                    "   e toque em \"Adicionar atalho a Meus arquivos\".\n" +
                                    "2) Instale o app: $apk\n3) No app, entre com sua conta Microsoft."
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), "Enviar convite"))
                            novo = true
                        } catch (e: Exception) {
                            snack.showSnackbar(e.message ?: "Erro ao gerar link")
                        } finally { gerando = false }
                    }
                }) { Text(if (gerando) "Gerando link…" else "Convidar (gerar link)") }
                Spacer(Modifier.height(8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Membros", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (souDono) TextButton(onClick = { novo = true }) { Text("+ Adicionar") }
            }
            membros.forEach { m ->
                Row(Modifier.fillMaxWidth().clickable(enabled = souDono) { editar = m }.padding(vertical = 10.dp)) {
                    Icon(Icons.Default.Person, null, Modifier.padding(end = 10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.nome, fontSize = 16.sp)
                        Text(m.email, fontSize = 12.sp, color = Color.Gray)
                    }
                    Text(Permissao.texto[m.permissao] ?: m.permissao, fontSize = 13.sp)
                }
                HorizontalDivider()
            }
            if (membros.isEmpty()) Text("Nenhum membro cadastrado: quem usa é o dono.", color = Color.Gray)
        }
    }
    if (novo || editar != null) DialogoMembro(editar, souDono, { novo = false; editar = null }) { nome, email, perm ->
        db.salvarMembro(editar?.id, nome, email, perm); novo = false; editar = null
    }
}

@Composable
fun DialogoMembro(m: Membro?, podeRemover: Boolean, fechar: () -> Unit, salvar: (String, String, String) -> Unit) {
    val db = Db.get(LocalContext.current)
    var nome by remember { mutableStateOf(m?.nome ?: "") }
    var email by remember { mutableStateOf(m?.email ?: "") }
    var perm by remember { mutableStateOf(m?.permissao ?: "marcar") }
    AlertDialog(onDismissRequest = fechar, title = { Text(if (m == null) "Novo membro" else "Membro") },
        text = {
            Column {
                OutlinedTextField(nome, { nome = it }, label = { Text("Nome") }, singleLine = true)
                OutlinedTextField(email, { email = it }, label = { Text("E-mail da conta Microsoft") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Spacer(Modifier.height(8.dp))
                Permissao.ordem.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { perm = p }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = perm == p, onClick = { perm = p })
                        Text(Permissao.texto[p] ?: p)
                    }
                }
                if (m != null && podeRemover) TextButton(onClick = { db.excluir("membros", m.id); fechar() }) {
                    Text("Remover do grupo", color = Color(0xFFC62828))
                }
            }
        },
        confirmButton = { TextButton(enabled = nome.isNotBlank(), onClick = { salvar(nome.trim(), email.trim(), perm) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = fechar) { Text("Cancelar") } })
}

// =====================================================================================
// Configurações

@Composable
fun TelaConfig(db: Db, od: OneDrive, snack: SnackbarHostState, sincronizar: () -> Unit,
               procurarAtualizacao: () -> Unit, voltar: () -> Unit) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var nome by remember { mutableStateOf(db.config("meu_nome", "") ?: "") }
    var clientId by remember { mutableStateOf(od.clientId) }
    var pasta by remember { mutableStateOf(od.pasta) }
    var conectado by remember { mutableStateOf(od.conectado) }
    var codigo by remember { mutableStateOf<CodigoLogin?>(null) }
    var perguntaCriar by remember { mutableStateOf(false) }

    suspend fun conferirPasta() {
        try {
            val grupo = withContext(Dispatchers.IO) { if (od.pastaExiste()) od.grupo() else null }
            Config.conferirAmbiente(grupo)
            if (grupo != null) { snack.showSnackbar("Grupo encontrado. Sincronizando…"); sincronizar() }
            else perguntaCriar = true
        } catch (e: Exception) { snack.showSnackbar(e.message ?: "Erro") }
    }

    Scaffold(topBar = { Barra("Configurações", if (conectado) voltar else null) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("Seu nome", fontWeight = FontWeight.Bold)
            OutlinedTextField(nome, { nome = it; db.setConfig("meu_nome", it.trim()) },
                label = { Text("Como aparece nas listas") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))

            Text("Conta Microsoft (OneDrive)", fontWeight = FontWeight.Bold)
            if (conectado) {
                Text("${od.nomeConta()} — ${od.conta}")
                Text("Permissão no grupo: ${Permissao.texto[db.minhaPermissao()]}", fontSize = 13.sp)
                Row {
                    OutlinedButton(onClick = { od.sair(); conectado = false }) { Text("Sair") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = sincronizar) { Text("Sincronizar agora") }
                }
            } else {
                OutlinedTextField(clientId, { clientId = it; od.clientId = it },
                    label = { Text("Client ID do Azure") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(modifier = Modifier.padding(top = 6.dp), onClick = {
                    escopo.launch {
                        try {
                            val c = withContext(Dispatchers.IO) { od.iniciarLogin() }
                            codigo = c
                            od.aguardarLogin(c)
                            codigo = null; conectado = true
                            if (db.config("meu_nome", "").isNullOrBlank()) {
                                nome = od.nomeConta().substringBefore(" ")
                                db.setConfig("meu_nome", nome)
                            }
                            db.setConfig("meu_email", od.conta)
                            conferirPasta()
                        } catch (e: Exception) {
                            codigo = null
                            snack.showSnackbar(e.message ?: "Erro no login")
                        }
                    }
                }) { Text("Entrar com a conta Microsoft") }
            }
            Spacer(Modifier.height(16.dp))

            Text("Pasta do grupo no OneDrive", fontWeight = FontWeight.Bold)
            OutlinedTextField(pasta, { pasta = it }, label = { Text("Nome da pasta") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            if (conectado) TextButton(onClick = { od.pasta = pasta; escopo.launch { conferirPasta() } }) {
                Text("Usar esta pasta")
            }
            Spacer(Modifier.height(16.dp))

            Text("Versão ${BuildConfig.VERSION_NAME} • ${Config.textoAmbiente()}", fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = procurarAtualizacao) { Text("Procurar atualização") }
            Text("Aparelho: ${db.devId}", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
        }
    }

    codigo?.let { c ->
        AlertDialog(onDismissRequest = {}, title = { Text("Entrar com a Microsoft") },
            text = {
                Column {
                    Text("1) Toque em Abrir página\n2) Digite o código:")
                    Text(c.codigoUsuario, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 12.dp))
                    Text("3) Entre com sua conta e volte para o app. Ele continua sozinho.", fontSize = 13.sp)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("código", c.codigoUsuario))
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url)))
                }) { Text("Copiar código e abrir página") }
            })
    }
    if (perguntaCriar) Confirmar("Grupo não encontrado",
        "A pasta \"${od.pasta}\" não tem um grupo. Criar um grupo novo nela? Você será o dono.\n\n" +
                "Se alguém compartilhou a pasta com você, responda Não e adicione o atalho no OneDrive primeiro.",
        { perguntaCriar = false }) {
        perguntaCriar = false
        escopo.launch {
            try {
                withContext(Dispatchers.IO) { od.criarGrupo("Família", db.meuNome) }
                if (db.membros().isEmpty()) db.salvarMembro(null, db.meuNome, od.conta, "dono")
                if (db.produtos().isEmpty()) PRODUTOS_INICIAIS.forEach { (n, c, u) -> db.salvarProduto(null, n, c, u, 0.0) }
                sincronizar()
                snack.showSnackbar("Grupo criado.")
            } catch (e: Exception) { snack.showSnackbar(e.message ?: "Erro") }
        }
    }
}

// =====================================================================================
// Diálogos comuns

@Composable
fun DialogoTexto(titulo: String, rotulo: String, inicial: String, fechar: () -> Unit, ok: (String) -> Unit) {
    var txt by remember { mutableStateOf(inicial) }
    AlertDialog(onDismissRequest = fechar, title = { Text(titulo) },
        text = { OutlinedTextField(txt, { txt = it }, label = { Text(rotulo) }, singleLine = true) },
        confirmButton = { TextButton(enabled = txt.isNotBlank(), onClick = { ok(txt.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = fechar) { Text("Cancelar") } })
}

@Composable
fun Confirmar(titulo: String, msg: String, nao: () -> Unit, sim: () -> Unit) {
    AlertDialog(onDismissRequest = nao, title = { Text(titulo) }, text = { Text(msg) },
        confirmButton = { TextButton(onClick = sim) { Text("Sim") } },
        dismissButton = { TextButton(onClick = nao) { Text("Não") } })
}

@Composable
fun DialogoAtualizacao(a: Atualizacao, fechar: () -> Unit) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var progresso by remember { mutableStateOf<Float?>(null) }
    var erro by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (progresso == null) fechar() },
        title = { Text("Atualização ${a.versao}") },
        text = {
            Column {
                Text(a.notas.take(500).ifEmpty { "Nova versão disponível." })
                progresso?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) }
                erro?.let { Text(it, color = Color(0xFFC62828)) }
            }
        },
        confirmButton = {
            TextButton(enabled = progresso == null, onClick = {
                progresso = 0f
                escopo.launch {
                    try {
                        val arq = Updater.baixar(ctx, a) { p -> progresso = p }
                        if (!Updater.instalar(ctx, arq)) erro = "Libere \"instalar apps desconhecidos\" e toque em Atualizar de novo."
                        progresso = null
                    } catch (e: Exception) { erro = e.message; progresso = null }
                }
            }) { Text("Atualizar") }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Depois") } })
}
