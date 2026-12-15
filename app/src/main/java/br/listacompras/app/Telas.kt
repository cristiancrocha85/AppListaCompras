package br.listacompras.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import kotlinx.coroutines.launch

private val VERMELHO = Color(0xFFC62828)

// =====================================================================================
// Boas-vindas: entra sem cadastro (só o nome) ou com a conta Google

@Composable
fun TelaBoasVindas(snack: SnackbarHostState, temConvite: Boolean, entrou: () -> Unit) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var nome by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }

    fun tentar(acao: suspend () -> Unit) {
        ocupado = true
        escopo.launch {
            try { acao(); entrou() }
            catch (e: Exception) { snack.showSnackbar(e.message ?: "Não deu para entrar. Confira a internet.") }
            finally { ocupado = false }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).padding(24.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center) {
            IconeProduto("", "cat_mercearia", "Mercearia", null, 72.dp)
            Spacer(Modifier.height(12.dp))
            Text(if (Config.EH_TESTE) "Lista TESTE" else "Lista de Compras", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(if (temConvite) "Você recebeu um convite para uma lista. Diga seu nome para entrar."
                 else "Listas de compras compartilhadas com quem você quiser.", color = Color.DarkGray)
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(nome, { nome = it }, label = { Text("Seu nome") }, singleLine = true,
                supportingText = { Text("É assim que você aparece para quem compartilha listas com você.") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth())
            Button(onClick = { tentar { Nuvem.entrarSemConta(ctx, nome.trim()) } },
                enabled = nome.isNotBlank() && !ocupado, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Começar")
            }
            Text("Não precisa de cadastro nem de e-mail.", fontSize = 12.sp, color = Color.Gray,
                modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(28.dp))
            HorizontalDivider()
            TextButton(enabled = !ocupado, onClick = {
                tentar {
                    ContaGoogle.entrar(ctx.activity())
                    if (Nuvem.nome(ctx).isBlank())
                        ctx.getSharedPreferences("lista", Context.MODE_PRIVATE).edit()
                            .putString("nome", nome.trim().ifBlank { Nuvem.usuario?.displayName?.substringBefore(" ") ?: "" }).apply()
                }
            }) { Text("Já liguei uma conta Google antes: entrar com ela") }
            if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            TextButton(onClick = { abrir(ctx, Config.PRIVACIDADE) }) { Text("Política de privacidade", fontSize = 12.sp) }
        }
    }
}

// =====================================================================================
// Minhas listas

/** Aviso fechado no X enquanto o app está aberto (some ao fechar o app; aí o aviso volta). */
private var avisoFechadoAgora = ""

@Composable
fun TelaListas(listas: List<Lista>, contatos: List<Contato>, aviso: Aviso?, novidades: Novidades?,
               snack: SnackbarHostState, ir: (Tela) -> Unit) {
    val ctx = LocalContext.current
    var vistoAte by remember { mutableStateOf(Avisos.catalogoVisto(ctx)) }
    val novosNomes = novidades?.depoisDe(vistoAte).orEmpty()
    var novaLista by remember { mutableStateOf(false) }
    var colarLink by remember { mutableStateOf(false) }
    var indicar by remember { mutableStateOf(false) }
    // O X só esconde o aviso até o app ser aberto de novo (não fica guardado). Mensagem nova aparece na hora.
    var avisoFechado by remember { mutableStateOf(avisoFechadoAgora) }
    val abertas = listas.filter { it.aberta }.sortedByDescending { it.criadaEm }
    val parciais = listas.filter { it.parcial }.sortedByDescending { it.encerradaEm ?: it.criadaEm }
    val concluidas = listas.filter { !it.aberta && !it.parcial }.sortedByDescending { it.encerradaEm ?: it.criadaEm }
    val destaque = abertas.firstOrNull()
    val outras = abertas.drop(1) + parciais + concluidas
    val cor = MaterialTheme.colorScheme.primary
    val hora = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val saudacao = when (hora) { in 5..11 -> "Bom dia,"; in 12..17 -> "Boa tarde,"; else -> "Boa noite," }

    Scaffold(
        containerColor = Cores.Fundo,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { novaLista = true }, containerColor = cor, contentColor = Color.White,
                shape = RoundedCornerShape(18.dp),
                icon = { Icon(Icons.Default.Add, null) }, text = { Text("Nova lista", fontWeight = FontWeight.Bold) })
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "topo") {
                Box {
                    Box(Modifier.fillMaxWidth().height(if (destaque != null) 150.dp else 120.dp)
                        .background(cor, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)))
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 18.dp, bottom = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(saudacao, color = Color.White.copy(alpha = .85f), fontSize = 13.sp)
                                Text(Nuvem.nome(ctx).ifBlank { "Olá!" } + if (Config.EH_TESTE) "  · TESTE" else "",
                                    color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            BotaoTopo(Icones.Qr, "Indicar o app (QR Code)") { indicar = true }
                            Spacer(Modifier.width(8.dp))
                            BotaoTopo(Icons.Default.Settings, "Configurações") { ir(Tela.Configuracoes) }
                        }
                        if (destaque != null) CartaoDestaque(destaque) { ir(Tela.Lista(destaque.id)) }
                        else Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(6.dp)) {
                            Column(Modifier.padding(18.dp)) {
                                Text("Nenhuma compra em andamento", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Cores.Texto)
                                Text("Crie uma lista em \"Nova lista\". Se alguém mandou um link, toque nele ou em \"Entrar por link\".",
                                    fontSize = 13.sp, color = Cores.Suave, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
            item(key = "atalhos") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Atalho(Icons.Default.Add, "Nova lista", Cores.VerdeClaro, cor, Modifier.weight(1f)) { novaLista = true }
                    Atalho(Icones.Link, "Entrar por link", Cores.LaranjaClaro, Cores.Laranja, Modifier.weight(1f)) { colarLink = true }
                    Atalho(Icones.Pessoas, "Pessoas", Cores.AzulClaro, Cores.Azul, Modifier.weight(1f)) { ir(Tela.Configuracoes) }
                }
            }
            if (aviso != null && aviso.ativo && aviso.texto.isNotBlank() && avisoFechado != aviso.texto) item(key = "aviso") {
                Faixa("📢", aviso.texto, Cores.Aviso, Cores.AvisoTexto) {
                    avisoFechado = aviso.texto
                    avisoFechadoAgora = aviso.texto
                }
            }
            if (novosNomes.isNotEmpty()) item(key = "novidades") {
                Faixa("🆕", (if (novosNomes.size == 1) "Produto novo: " else "${novosNomes.size} produtos novos: ") +
                    resumoNomes(novosNomes, 3), Cores.VerdeClaro, Color(0xFF1F4D2E)) {
                    val ate = novidades?.em ?: System.currentTimeMillis()
                    vistoAte = ate
                    Avisos.marcarCatalogoVisto(ctx, ate)
                }
            }
            if (outras.isNotEmpty()) item(key = "titulo") {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.Bottom) {
                    Text("Minhas listas", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = Cores.Texto, modifier = Modifier.weight(1f))
                    Text("${listas.size} ${if (listas.size == 1) "lista" else "listas"}", fontSize = 13.sp, color = Cores.Suave)
                }
            }
            items(outras, key = { it.id }) { l -> CartaoLista(l) { ir(Tela.Lista(l.id)) } }
        }
    }
    if (novaLista) DialogoNovaLista(contatos.filter { !it.removido }, { novaLista = false }) { nome, pessoas ->
        novaLista = false
        ir(Tela.Lista(Nuvem.criarLista(ctx, nome, pessoas)))
    }
    if (indicar) DialogoIndicar { indicar = false }
    if (colarLink) DialogoTexto("Entrar numa lista", "Cole aqui o link que recebeu", "", { colarLink = false }) { txt ->
        colarLink = false
        val c = Config.lerConvite(txt)
        if (c == null) Toast(ctx, "Esse texto não tem um link de lista.")
        else MainActivity.convitePendente.value = c
    }
}

@Composable
private fun BotaoTopo(icone: androidx.compose.ui.graphics.vector.ImageVector, descricao: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = .16f),
        modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icone, descricao, tint = Color.White, modifier = Modifier.size(22.dp)) }
    }
}

@Composable
private fun Atalho(icone: androidx.compose.ui.graphics.vector.ImageVector, texto: String, fundo: Color, tinta: Color,
                   modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = Color.White, modifier = modifier) {
        Column(Modifier.padding(vertical = 14.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(40.dp).background(fundo, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(icone, null, tint = tinta, modifier = Modifier.size(22.dp))
            }
            Text(texto, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Cores.Texto,
                modifier = Modifier.padding(top = 6.dp), maxLines = 1)
        }
    }
}

@Composable
private fun Faixa(simbolo: String, texto: String, fundo: Color, tinta: Color, fechar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
        .background(fundo, RoundedCornerShape(16.dp)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("$simbolo  $texto", Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 14.sp, color = tinta)
        IconButton(onClick = fechar) { Icon(Icons.Default.Close, "Fechar", tint = tinta) }
    }
}

/** O cartão grande da compra em andamento: progresso, gasto, orçamento e o que falta. */
@Composable
private fun CartaoDestaque(l: Lista, abrir: () -> Unit) {
    val itens by remember(l.id) { Nuvem.itens(l.id) }.collectAsState(initial = emptyList())
    val comprados = itens.count { it.comprado }
    val gasto = itens.filter { it.comprado }.sumOf { it.subtotal }
    val faltando = itens.filter { !it.comprado }
    val outros = l.membros.filter { it != Nuvem.uid }.map { l.nomeDe(it) }
    val cor = MaterialTheme.colorScheme.primary
    Card(onClick = abrir, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(6.dp)) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("COMPRANDO AGORA", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = cor,
                    modifier = Modifier.background(cor.copy(alpha = .12f), RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                Spacer(Modifier.weight(1f))
                if (outros.isNotEmpty()) Text("com " + juntarNomes(outros), fontSize = 12.sp, color = Cores.Suave, maxLines = 1)
            }
            Text(l.nome, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Cores.Texto, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text("$comprados de ${itens.size} itens", fontSize = 13.sp, color = Cores.Suave, modifier = Modifier.weight(1f))
                Text(moeda(gasto) + if (l.orcamento > 0) " de ${moeda(l.orcamento)}" else "", fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, color = if (l.orcamento > 0 && gasto > l.orcamento) VERMELHO else Cores.Texto)
            }
            LinearProgressIndicator(progress = { if (itens.isEmpty()) 0f else comprados.toFloat() / itens.size },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(10.dp), color = cor, trackColor = Cores.Trilho,
                strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                faltando.take(4).forEach { i ->
                    Box(Modifier.padding(end = 6.dp).size(34.dp).background(Cores.Fundo, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center) { IconeProduto(i.nome, i.icone, i.categoria, null, 26.dp) }
                }
                if (faltando.isNotEmpty()) Text(if (faltando.size > 4) "+ ${faltando.size - 4} faltando" else "faltando",
                    fontSize = 13.sp, color = Cores.Suave)
                else Text(if (itens.isEmpty()) "Lista vazia" else "Tudo no carrinho!", fontSize = 13.sp, color = Cores.Suave)
                Spacer(Modifier.weight(1f))
                Text("Continuar →", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = cor)
            }
        }
    }
}

private fun juntarNomes(n: List<String>) = when (n.size) {
    1 -> n[0]
    2 -> "${n[0]} e ${n[1]}"
    else -> "${n[0]}, ${n[1]} e mais ${n.size - 2}"
}

@Composable
private fun CartaoLista(l: Lista, abrir: () -> Unit) {
    val pessoas = l.membros.size
    val compartilhada = if (pessoas > 1) " · $pessoas pessoas" else ""
    val cor = MaterialTheme.colorScheme.primary
    val (info, corInfo) = when {
        l.aberta -> "Aberta desde ${dataTxt(l.criadaEm)}$compartilhada" to Cores.Suave
        l.parcial -> ("Parcial" + (if (l.faltaram > 0) " · faltaram ${l.faltaram} ${if (l.faltaram == 1) "item" else "itens"}" else "")) to Cores.Laranja
        else -> "Concluída em ${dataTxt(l.encerradaEm)}$compartilhada" to Cores.Suave
    }
    Surface(onClick = abrir, shape = RoundedCornerShape(18.dp), color = Color.White,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .then(if (!l.aberta && !l.parcial) Modifier.alpha(.78f) else Modifier)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val (fundo, tinta) = when { l.aberta -> Cores.VerdeClaro to cor; l.parcial -> Cores.LaranjaClaro to Cores.Laranja; else -> Cores.Trilho to Cores.Suave }
            Box(Modifier.size(46.dp).background(fundo, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(if (l.aberta) Icons.Default.ShoppingCart else Icons.Default.Check, null, tint = tinta)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(l.nome, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Cores.Texto, maxLines = 1)
                Text(info, fontSize = 12.sp, color = corInfo, fontWeight = if (l.parcial) FontWeight.SemiBold else FontWeight.Normal)
            }
            if (l.parcial) Text("Continuar", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Cores.Laranja,
                modifier = Modifier.background(Cores.LaranjaClaro, RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

// =====================================================================================
// Uma lista (modo mercado)

@Composable
fun TelaLista(id: String, porId: Map<String, Produto>, produtos: List<Produto>, precos: Map<String, Double>,
              frequentes: List<String>, snack: SnackbarHostState, ir: (Tela) -> Unit) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var lista by remember(id) { mutableStateOf<Lista?>(null) }
    var carregou by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { Nuvem.lista(id).collect { lista = it; carregou = true } }
    val itens by remember(id) { Nuvem.itens(id) }.collectAsState(initial = emptyList())

    val l = lista
    if (l == null) {
        Scaffold(topBar = { Barra("Lista", { ir(Tela.Listas) }) }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (carregou) Text("Você não participa mais desta lista.", color = Color.Gray)
                else CircularProgressIndicator()
            }
        }
        return
    }
    val souDono = l.dono == Nuvem.uid

    // Tela sempre acesa enquanto a lista está aberta (para usar no mercado)
    DisposableEffect(l.aberta) {
        val janela = ctx.activity().window
        if (l.aberta) janela.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { janela.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    var adicionar by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<Item?>(null) }
    var comprando by remember { mutableStateOf<Item?>(null) }
    var confirmarFim by remember { mutableStateOf(false) }
    var confirmarExcluir by remember { mutableStateOf(false) }
    var confirmarSair by remember { mutableStateOf(false) }
    var renomear by remember { mutableStateOf(false) }
    var copiar by remember { mutableStateOf<List<Item>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var orcar by remember { mutableStateOf(false) }

    /** Desmarcar com "Desfazer". */
    fun desmarcar(l: Lista, it2: Item) {
        Nuvem.marcar(ctx, l, it2, false, itens)
        escopo.launch {
            if (snack.showSnackbar("${it2.nome} voltou para a lista", "Desfazer", duration = SnackbarDuration.Short)
                == SnackbarResult.ActionPerformed) Nuvem.marcar(ctx, l, it2, true, itens, it2.quantidade, it2.valorUnit, it2.unidade)
        }
    }

    val ordemCat = { c: String -> CATEGORIAS.indexOf(c).let { if (it < 0) CATEGORIAS.size else it } }
    val pendentes = itens.filter { !it.comprado }.sortedWith(compareBy<Item>({ ordemCat(it.categoria) }, { chaveOrdem(it.nome) }))
    val comprados = itens.filter { it.comprado }.sortedBy { chaveOrdem(it.nome) }
    val totalComprado = comprados.sumOf { it.subtotal }
    val totalGeral = itens.sumOf { it.subtotal }
    // previsto = o que já está no carrinho + o que falta, pelo último preço que eu paguei
    val previsto = totalComprado + pendentes.sumOf { if (it.valorUnit > 0) it.subtotal else it.quantidade * precoSugerido(precos, it) }
    val somaQtd = itens.sumOf { it.quantidade }

    var filtro by remember { mutableStateOf(0) }   // 0 faltando, 1 no carrinho, 2 tudo
    val cor = MaterialTheme.colorScheme.primary
    val progresso = if (itens.isEmpty()) 0f else comprados.size.toFloat() / itens.size

    Scaffold(
        containerColor = Cores.Fundo,
        topBar = {
            Column(Modifier.fillMaxWidth().background(cor).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BotaoClaro(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") { ir(Tela.Listas) }
                    Text((if (Config.EH_TESTE) "TESTE · " else "") + l.nome, color = Color.White, fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                    BotaoClaro(Icons.Default.Share, "Compartilhar") { ir(Tela.Compartilhar(id)) }
                    Spacer(Modifier.width(8.dp))
                    Box {
                        BotaoClaro(Icons.Default.MoreVert, "Mais opções") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Enviar como texto") }, onClick = {
                                menu = false; compartilhar(ctx, textoDaLista(l, pendentes, comprados), null)
                            })
                            DropdownMenuItem(text = { Text(if (l.orcamento > 0) "Orçamento: ${moeda(l.orcamento)}" else "Definir orçamento") },
                                onClick = { menu = false; orcar = true })
                            DropdownMenuItem(text = { Text("Renomear") }, onClick = { menu = false; renomear = true })
                            if (!l.aberta && souDono) DropdownMenuItem(text = { Text("Reabrir a lista") },
                                onClick = { menu = false; Nuvem.reabrir(l) })
                            if (souDono) DropdownMenuItem(text = { Text("Excluir lista", color = VERMELHO) },
                                onClick = { menu = false; confirmarExcluir = true })
                            else DropdownMenuItem(text = { Text("Sair da lista", color = VERMELHO) },
                                onClick = { menu = false; confirmarSair = true })
                        }
                    }
                }
                Row(Modifier.padding(top = 14.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                        CircularProgressIndicator(progress = { progresso }, modifier = Modifier.fillMaxSize(), color = Color(0xFFB9F09A),
                            trackColor = Color.White.copy(alpha = .2f), strokeWidth = 7.dp, gapSize = 0.dp)
                        Text("${(progresso * 100).toInt()}%", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    }
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(if (l.aberta) "No carrinho" else "Total da compra", color = Color.White.copy(alpha = .85f), fontSize = 13.sp)
                        Text(moeda(if (l.aberta) totalComprado else totalGeral), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        Text("${comprados.size} de ${itens.size} itens" +
                            if (l.aberta && pendentes.isNotEmpty() && previsto > totalComprado) " · previsto ${moeda(previsto)}" else "",
                            color = Color.White.copy(alpha = .85f), fontSize = 12.sp)
                    }
                }
                if (l.orcamento > 0) {
                    val gasto = if (l.aberta) totalComprado else totalGeral
                    val conta = if (l.aberta) maxOf(previsto, totalComprado) else totalGeral
                    val (txt, corTxt) = when {
                        gasto > l.orcamento -> "Passou em ${moeda(gasto - l.orcamento)}" to Color(0xFFFFC2B8)
                        l.aberta && conta > l.orcamento -> "Previsto passa em ${moeda(conta - l.orcamento)}" to Color(0xFFFFD9A8)
                        else -> "sobra ${moeda(l.orcamento - conta)}" to Color(0xFFC9F2B4)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).background(Color.White.copy(alpha = .12f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text("Orçamento ${moeda(l.orcamento)}", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(txt, color = corTxt, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (l.aberta) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { confirmarFim = true }, enabled = itens.isNotEmpty(),
                                modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                                border = androidx.compose.foundation.BorderStroke(2.dp, cor)) {
                                Text("Encerrar compra", fontWeight = FontWeight.Bold, color = cor)
                            }
                            Button(onClick = { adicionar = true }, modifier = Modifier.weight(1f).height(52.dp),
                                shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = cor)) {
                                Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Adicionar", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Text((if (l.parcial) "Compra parcial" else "Compra concluída") +
                            " em ${dataTxt(l.encerradaEm)} por ${l.nomeDe(l.encerradaPor)}", fontSize = 13.sp, color = Cores.Suave)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { copiar = itens }, modifier = Modifier.weight(1f).height(52.dp),
                                shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = cor)) {
                                Text("Comprar de novo", fontWeight = FontWeight.Bold)
                            }
                            if (l.parcial) OutlinedButton(onClick = { Nuvem.reabrir(l) }, modifier = Modifier.weight(1f).height(52.dp),
                                shape = RoundedCornerShape(16.dp), border = androidx.compose.foundation.BorderStroke(2.dp, Cores.Laranja)) {
                                Text("Continuar esta lista", fontWeight = FontWeight.Bold, color = Cores.Laranja)
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (l.aberta && itens.isNotEmpty()) item(key = "filtros") {
                Row(Modifier.padding(top = 12.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pilula("Faltando ${pendentes.size}", filtro == 0) { filtro = 0 }
                    Pilula("No carrinho ${comprados.size}", filtro == 1) { filtro = 1 }
                    Pilula("Tudo", filtro == 2) { filtro = 2 }
                }
            }
            if (itens.isEmpty()) item {
                Text("Lista vazia. Toque em \"Adicionar\" para colocar produtos.", color = Cores.Suave,
                    modifier = Modifier.padding(vertical = 32.dp, horizontal = 8.dp))
            }
            if (l.aberta) {
                if (filtro != 1) {
                    var catAtual = ""
                    pendentes.forEach { it2 ->
                        if (it2.categoria != catAtual) {
                            catAtual = it2.categoria
                            val c = catAtual
                            item(key = "cat_$c") { Cabecalho(c, cor) }
                        }
                        item(key = it2.id) { LinhaItem(it2, porId, true, precoSugerido(precos, it2), { c -> if (c) comprando = it2 else desmarcar(l, it2) }) { editando = it2 } }
                    }
                    if (filtro == 0 && pendentes.isEmpty() && itens.isNotEmpty()) item(key = "tudo") {
                        Text("Tudo no carrinho! Toque em \"Encerrar compra\" quando terminar.", color = Cores.Suave,
                            modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp))
                    }
                }
                if (filtro != 0 && comprados.isNotEmpty()) {
                    item(key = "carrinho") { Cabecalho("No carrinho (${comprados.size})", Cores.Suave) }
                    items(comprados, key = { it.id }) { it2 -> LinhaItem(it2, porId, true, 0.0, { c -> if (c) comprando = it2 else desmarcar(l, it2) }) { editando = it2 } }
                }
            } else {
                if (comprados.isNotEmpty()) item(key = "comprado") { Cabecalho("Comprado · ${moeda(totalComprado)}", cor) }
                items(comprados, key = { it.id }) { it2 -> LinhaItem(it2, porId, false, 0.0) }
                if (pendentes.isNotEmpty()) item(key = "naocomprado") { Cabecalho("Não comprado (${pendentes.size})", Cores.Laranja) }
                items(pendentes, key = { it.id }) { it2 -> LinhaItem(it2, porId, false, 0.0) }
            }
        }
    }

    if (orcar) {
        var v by remember { mutableStateOf(centesimos(l.orcamento)) }
        AlertDialog(onDismissRequest = { orcar = false },
            title = { Text("Orçamento da compra") },
            text = {
                Column {
                    Text("Quanto você quer gastar nesta lista? O app avisa se o previsto passar disso.", fontSize = 14.sp)
                    CampoValor(v, { v = it }, rotulo = "Limite")
                }
            },
            confirmButton = { TextButton(onClick = { orcar = false; Nuvem.definirOrcamento(l, v / 100.0) }) { Text("Salvar") } },
            dismissButton = {
                TextButton(onClick = { orcar = false; if (l.orcamento > 0) Nuvem.definirOrcamento(l, 0.0) }) {
                    Text(if (l.orcamento > 0) "Tirar orçamento" else "Cancelar")
                }
            })
    }

    if (adicionar) DialogoAdicionar(produtos, itens, frequentes, { adicionar = false },
        noCatalogo = { p, q, un, obs -> Nuvem.adicionarItem(id, p, q, 0.0, un, obs) },
        avulso = { nome, q, un, obs -> Nuvem.adicionarAvulso(id, nome, q, 0.0, un, obs) },
        somar = { item, q -> Nuvem.somarQuantidade(id, item, q) },
        trocar = { item, q, un -> Nuvem.alterarItem(id, item, q, item.valorUnit, un) })
    comprando?.let { item ->
        DialogoComprar(item, porId, precos, { comprando = null }) { q, v, un, resto ->
            comprando = null
            Nuvem.marcar(ctx, l, item, true, itens, q, v, un, resto)
        }
    }
    editando?.let { item ->
        DialogoItem(item, porId, precos, { editando = null },
            salvar = { q, v, un, obs -> editando = null; Nuvem.alterarItem(id, item, q, v, un, obs) },
            remover = {
                editando = null
                Nuvem.removerItem(id, item)
                escopo.launch {
                    if (snack.showSnackbar("${item.nome} saiu da lista", "Desfazer", duration = SnackbarDuration.Short)
                        == SnackbarResult.ActionPerformed) Nuvem.restaurarItem(id, item)
                }
            })
    }
    if (confirmarFim) {
        val faltam = pendentes.size
        Confirmar("Encerrar compra",
            if (faltam == 0) "Todos os itens foram comprados. Fechar a lista?"
            else "$faltam ${if (faltam == 1) "item não foi comprado e fica" else "itens não foram comprados e ficam"} " +
                "com valor R$ 0,00. A lista fecha como compra parcial.\n\nDepois é só tocar em \"Continuar esta lista\" " +
                "para comprar o que faltou: o que já foi comprado fica riscado, com o valor pago.",
            { confirmarFim = false }) { confirmarFim = false; Nuvem.encerrar(l, itens) }
    }
    copiar?.let { base ->
        DialogoTexto("Nova lista", "Nome da nova lista", "Mercado ${hojeTxt()}", { copiar = null }) { nome ->
            copiar = null
            ir(Tela.Lista(Nuvem.copiarLista(ctx, l, base, nome)))
        }
    }
    if (renomear) DialogoTexto("Renomear", "Nome da lista", l.nome, { renomear = false }) { renomear = false; Nuvem.renomear(l, it) }
    if (confirmarExcluir) Confirmar("Excluir lista", "Excluir \"${l.nome}\" para todos que participam?", { confirmarExcluir = false }) {
        confirmarExcluir = false
        escopo.launch {
            try { Nuvem.excluirLista(l); ir(Tela.Listas) }
            catch (e: Exception) { snack.showSnackbar(e.message ?: "Não deu para excluir agora. Confira a internet.") }
        }
    }
    if (confirmarSair) Confirmar("Sair da lista", "Você deixa de ver \"${l.nome}\". Para voltar, precisa de um link novo.",
        { confirmarSair = false }) { confirmarSair = false; Nuvem.sairDaLista(l); ir(Tela.Listas) }
}

@Composable
private fun Cabecalho(txt: String, cor: Color) {
    Text(txt.uppercase(), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = cor, letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 10.dp, start = 4.dp))
}

@Composable
private fun Pilula(txt: String, marcada: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(99.dp), color = if (marcada) Cores.Texto else Color.White) {
        Text(txt, color = if (marcada) Color.White else Cores.Texto, fontSize = 13.sp,
            fontWeight = if (marcada) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

@Composable
private fun BotaoClaro(icone: androidx.compose.ui.graphics.vector.ImageVector, descricao: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = .16f), modifier = Modifier.size(42.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icone, descricao, tint = Color.White) }
    }
}

private fun porUn(un: String) = when (un) { "un" -> "cada"; "fardo" -> "o fardo"; "pct" -> "o pacote"; else -> "o $un" }

/** A lista em texto, para mandar pelo WhatsApp a quem não tem o app. */
fun textoDaLista(l: Lista, pendentes: List<Item>, comprados: List<Item>): String {
    val b = StringBuilder("🛒 *${l.nome}*\n")
    var cat = ""
    pendentes.forEach {
        if (it.categoria != cat) { cat = it.categoria; b.append("\n_${cat}_\n") }
        b.append("☐ ${it.nome} — ${qtdUn(it.quantidade, it.unidade)}")
        if (it.obs.isNotBlank()) b.append(" (${it.obs})")
        b.append("\n")
    }
    if (comprados.isNotEmpty()) {
        b.append("\n✅ Já comprado:\n")
        comprados.forEach { b.append("☑ ${it.nome} — ${qtdUn(it.quantidade, it.unidade)}\n") }
    }
    b.append("\nFeito no app Lista de Compras: ${Config.DOWNLOAD}")
    return b.toString()
}

@Composable
private fun LinhaItem(it2: Item, porId: Map<String, Produto>, aberta: Boolean, sugestao: Double,
                      marcar: (Boolean) -> Unit = {}, editar: () -> Unit = {}) {
    val p = porId[it2.produtoId]
    val cor = MaterialTheme.colorScheme.primary
    val noCarrinho = aberta && it2.comprado
    Surface(onClick = editar, enabled = aberta, shape = RoundedCornerShape(16.dp),
        color = if (noCarrinho) Cores.Carrinho else Color.White, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconeProduto(it2.nome, it2.icone, it2.categoria, p?.iconePng, 42.dp,
                Modifier.padding(end = 12.dp).then(if (noCarrinho) Modifier.alpha(.55f) else Modifier))
            Column(Modifier.weight(1f)) {
                Text(it2.nome, fontSize = 16.sp, fontWeight = if (noCarrinho) FontWeight.SemiBold else FontWeight.Bold,
                    textDecoration = if (noCarrinho) TextDecoration.LineThrough else null,
                    color = if (noCarrinho) Cores.Suave else Cores.Texto)
                val estimado = if (aberta && !it2.comprado && it2.valorUnit <= 0 && sugestao > 0) "~ ${moeda(it2.quantidade * sugestao)}" else null
                val extra = listOfNotNull(qtdUn(it2.quantidade, it2.unidade), estimado,
                    it2.compradoPor.ifBlank { null }?.takeIf { it2.comprado },
                    if (it2.avulso) "fora do catálogo" else null).joinToString(" · ")
                Text(extra, fontSize = 12.sp, color = Cores.Suave)
                if (it2.obs.isNotBlank()) Text("📝 " + it2.obs, fontSize = 12.sp, color = Color(0xFF7A4E2D),
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            }
            if (it2.valorUnit > 0 || !aberta) Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                Text(moeda(it2.subtotal), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Cores.Texto)
                if (it2.quantidade != 1.0 && it2.valorUnit > 0)
                    Text("${moeda(it2.valorUnit)} ${porUn(it2.unidade)}", fontSize = 11.sp, color = Cores.Suave)
            }
            if (aberta) {
                Spacer(Modifier.width(10.dp))
                Surface(onClick = { marcar(!it2.comprado) }, shape = RoundedCornerShape(14.dp),
                    color = if (it2.comprado) cor else Color.White,
                    border = if (it2.comprado) null else androidx.compose.foundation.BorderStroke(2.dp, Cores.Borda),
                    modifier = Modifier.size(46.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        if (it2.comprado) Icon(Icons.Default.Check, "Desmarcar ${it2.nome}", tint = Color.White)
                        else Icon(Icons.Default.Check, "Marcar ${it2.nome} como comprado", tint = Color.Transparent)
                    }
                }
            }
        }
    }
}

@Composable
fun DialogoNovaLista(contatos: List<Contato>, fechar: () -> Unit, criar: (String, List<Contato>) -> Unit) {
    var nome by remember { mutableStateOf("Mercado ${hojeTxt()}") }
    var marcados by remember { mutableStateOf(contatos.filter { it.sempre }.map { it.uid }.toSet()) }
    AlertDialog(onDismissRequest = fechar,
        title = { Text("Nova lista") },
        text = {
            Column {
                OutlinedTextField(nome, { nome = it }, label = { Text("Nome da lista") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                if (contatos.isNotEmpty()) {
                    Text("Compartilhar com:", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                        contatos.forEach { c ->
                            LinhaPessoa(c, c.uid in marcados,
                                marcar = { m -> marcados = if (m) marcados + c.uid else marcados - c.uid })
                        }
                    }
                    Text("⭐ = sempre compartilhar (já vem marcado nas próximas listas).", fontSize = 12.sp, color = Color.Gray)
                } else {
                    Text("Depois de criar, toque em Compartilhar para mandar o link. Quem entrar uma vez " +
                        "aparece aqui nas próximas listas, sem precisar de link.", fontSize = 12.sp, color = Color.Gray,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = nome.isNotBlank(), onClick = {
                criar(nome.trim(), contatos.filter { it.uid in marcados })
            }) { Text("Criar") }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Cancelar") } })
}

/** Uma pessoa com caixinha (opcional) e a estrela de "sempre compartilhar". */
@Composable
fun LinhaPessoa(c: Contato, marcado: Boolean?, marcar: (Boolean) -> Unit = {}, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (marcado != null) Checkbox(checked = marcado, onCheckedChange = marcar)
        else Icon(Icons.Default.Person, null, Modifier.padding(end = 10.dp))
        Text(c.nome, Modifier.weight(1f), fontSize = 16.sp)
        IconButton(onClick = { Nuvem.marcarSempre(c, !c.sempre) }) {
            Icon(Icons.Default.Star,
                if (c.sempre) "Sempre compartilhar: ligado" else "Sempre compartilhar: desligado",
                tint = if (c.sempre) Color(0xFFF9A825) else Color(0xFFD0D0D0))
        }
        extra()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialogoAdicionar(produtos: List<Produto>, itens: List<Item>, frequentes: List<String>, fechar: () -> Unit,
                     noCatalogo: (Produto, Double, String, String) -> Unit, avulso: (String, Double, String, String) -> Unit,
                     somar: (Item, Double) -> Unit, trocar: (Item, Double, String) -> Unit) {
    val naLista = remember(itens) { itens.filter { !it.comprado }.map { it.produtoId }.filter { it.isNotBlank() }.toSet() }
    // produto que já está na lista: pergunta antes (não deixa repetir)
    var repetido by remember { mutableStateOf<Item?>(null) }
    val ctx = LocalContext.current
    val cor = MaterialTheme.colorScheme.primary
    var busca by remember { mutableStateOf("") }
    var secao by remember { mutableStateOf("Todos") }
    var escolhido by remember { mutableStateOf<Produto?>(null) }
    var nomeAvulso by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf(100L) }
    var un by remember { mutableStateOf("un") }
    var obs by remember { mutableStateOf("") }
    var comObs by remember { mutableStateOf(false) }
    val chave = slug(busca)
    // só as seções que têm produto, na ordem dos corredores
    val secoes = remember(produtos) {
        listOf("Todos") + CATEGORIAS.filter { c -> produtos.any { it.categoria == c } } +
            produtos.map { it.categoria }.filter { it !in CATEGORIAS }.distinct()
    }
    val achados = remember(chave, secao, produtos) {
        // buscando, procura em todas as seções
        produtos.filter { (chave.isNotEmpty() || secao == "Todos" || it.categoria == secao) &&
            (chave.isEmpty() || slug(it.nome).contains(chave) || it.apelidos.any { a -> slug(a).contains(chave) }) }
    }
    val porIdP = remember(produtos) { produtos.associateBy { it.id } }
    val sempre = frequentes.mapNotNull { porIdP[it] }.filter { it.id !in naLista }.take(8)
    fun limpar() { escolhido = null; nomeAvulso = null; q = 100L; un = "un"; obs = ""; comObs = false }
    fun escolher(p: Produto) { escolhido = p; nomeAvulso = null; un = p.unidade; q = 100L; obs = ""; comObs = false }

    // Falar o nome do produto (reconhecimento de voz do próprio Android)
    val voz = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val txt = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!txt.isNullOrBlank()) {
            busca = txt
            produtos.firstOrNull { slug(it.nome) == slug(txt) || it.apelidos.any { a -> slug(a) == slug(txt) } }?.let { escolher(it) }
        }
    }

    fun adicionar() {
        val nome = escolhido?.nome ?: nomeAvulso ?: return
        val pid = escolhido?.id ?: ""
        val mesmos = itens.filter { (pid.isNotBlank() && it.produtoId == pid) || slug(it.nome) == slug(nome) }
        val pendente = mesmos.firstOrNull { !it.comprado }
        when {
            pendente != null -> repetido = pendente
            mesmos.isNotEmpty() -> repetido = mesmos.first()       // já comprado: pergunta se compra mais
            else -> {
                val quant = (q / 100.0).takeIf { it > 0 } ?: 1.0
                escolhido?.let { noCatalogo(it, quant, un, obs) } ?: nomeAvulso?.let { avulso(it, quant, un, obs) }
                Toast(ctx, "Adicionado: ${qtdUn(quant, un)} de $nome")
                limpar()   // continua aberto para o próximo
            }
        }
    }

    ModalBottomSheet(onDismissRequest = fechar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Cores.Fundo) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Adicionar à lista", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Cores.Texto, modifier = Modifier.weight(1f))
                IconButton(onClick = fechar) { Icon(Icons.Default.Close, "Fechar") }
            }
            // busca + microfone
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(52.dp)
                .background(Color.White, RoundedCornerShape(16.dp)).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = Cores.Suave)
                androidx.compose.foundation.text.BasicTextField(busca, { busca = it }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = Cores.Texto),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    decorationBox = { campo ->
                        if (busca.isEmpty()) Text("Buscar produto… (ex.: refri)", color = Cores.Suave, fontSize = 16.sp)
                        campo()
                    })
                if (busca.isNotEmpty()) IconButton(onClick = { busca = "" }) { Icon(Icons.Default.Close, "Limpar busca", tint = Cores.Suave) }
                IconButton(onClick = {
                    val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                        .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Fale o nome do produto")
                    try { voz.launch(i) } catch (_: Exception) { Toast(ctx, "Este celular não tem reconhecimento de voz.") }
                }) { Icon(Icones.Mic, "Falar o nome do produto", tint = cor) }
            }
            if (busca.isBlank() && sempre.isNotEmpty()) {
                Text("Você sempre compra", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Cores.Suave,
                    modifier = Modifier.padding(start = 18.dp, top = 4.dp))
                Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sempre.forEach { pr ->
                        Surface(onClick = { escolher(pr) }, shape = RoundedCornerShape(14.dp), color = Color.White) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconeProduto(pr.nome, pr.icone, pr.categoria, pr.iconePng, 22.dp, Modifier.padding(end = 6.dp))
                                Text(pr.nome, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cores.Texto)
                            }
                        }
                    }
                }
            }
            if (busca.isBlank()) Row(Modifier.padding(vertical = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                secoes.forEach { c -> Pilula(c, secao == c) { secao = c } }
            }
            // grade de produtos com as figuras
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (busca.isNotBlank() && produtos.none { slug(it.nome) == chave }) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Surface(onClick = { nomeAvulso = busca.trim().replaceFirstChar { it.uppercase() }; escolhido = null; un = "un"; q = 100L },
                        shape = RoundedCornerShape(16.dp), color = Color.White) {
                        Text("+ Adicionar \"${busca.trim()}\" (fora do catálogo)", color = cor, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(14.dp))
                    }
                }
                if (achados.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text("Nenhum produto encontrado.", color = Cores.Suave, modifier = Modifier.padding(8.dp))
                }
                items(achados.size, key = { achados[it].id }) { i ->
                    val pr = achados[i]
                    val sel = escolhido?.id == pr.id
                    Surface(onClick = { escolher(pr) }, shape = RoundedCornerShape(18.dp), color = Color.White,
                        border = if (sel) androidx.compose.foundation.BorderStroke(2.dp, cor) else null) {
                        Box {
                            Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp, start = 4.dp, end = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                IconeProduto(pr.nome, pr.icone, pr.categoria, pr.iconePng, 48.dp)
                                Text(pr.nome, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.SemiBold,
                                    color = Cores.Texto, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
                            }
                            if (pr.id in naLista) Text("na lista", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = cor,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                    .background(cor.copy(alpha = .12f), RoundedCornerShape(99.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
            }
            // painel do produto escolhido
            val p = escolhido
            val av = nomeAvulso
            if (p != null || av != null) {
                val nome = p?.nome ?: av!!
                val padrao = p?.unidade ?: "un"
                val passo = if (unidadeComVirgula(un)) 50L else 100L
                Surface(color = Color.White, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconeProduto(nome, p?.icone ?: "", p?.categoria ?: "Outros", p?.iconePng, 44.dp, Modifier.padding(end = 10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(nome, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = Cores.Texto, maxLines = 1)
                                Text(if (av != null) "Fora do catálogo: vai como sugestão" else "Valor você põe ao marcar",
                                    fontSize = 12.sp, color = Cores.Suave)
                            }
                            Row(Modifier.background(Cores.Fundo, RoundedCornerShape(14.dp)), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { q = maxOf(passo, q - passo) }) { Icon(Icones.Menos, "Menos", tint = cor) }
                                Text(if (unidadeComVirgula(un)) qtd(q / 100.0).let { if (it.contains(',')) it else "$it,00" } else (q / 100).toString(),
                                    fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = Cores.Texto,
                                    textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 40.dp))
                                IconButton(onClick = { q += passo }) { Icon(Icons.Default.Add, "Mais", tint = cor) }
                            }
                        }
                        EscolherUnidade(padrao, un, p?.unidades.orEmpty()) { un = it; if (!unidadeComVirgula(it)) q = maxOf(100L, q / 100 * 100) }
                        if (comObs) OutlinedTextField(obs, { obs = it.take(80) }, label = { Text("Observação") },
                            placeholder = { Text("ex.: sem lactose, marca X") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                        else TextButton(onClick = { comObs = true }, contentPadding = PaddingValues(0.dp)) { Text("+ observação (ex.: sem lactose)") }
                        Button(onClick = { adicionar() }, modifier = Modifier.fillMaxWidth().height(52.dp).padding(top = 4.dp),
                            shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = cor)) {
                            Text("Adicionar ${qtdUn(q / 100.0, un)} de $nome", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    repetido?.let { r ->
        val quant = (q / 100.0).takeIf { it > 0 } ?: 1.0
        val mesmaUn = r.unidade == un
        val novo = qtdUn(quant, un)
        AlertDialog(onDismissRequest = { repetido = null },
            title = { Text(if (r.comprado) "Já comprado" else "Produto repetido") },
            text = {
                Text(when {
                    r.comprado -> "${r.nome} já foi comprado nesta lista (${qtdUn(r.quantidade, r.unidade)}). " +
                        "Adicionar mais $novo para comprar?"
                    mesmaUn -> "${r.nome} já está na lista (${qtdUn(r.quantidade, r.unidade)}).\n\n" +
                        "Somar mais $novo? Fica ${qtdUn(r.quantidade + quant, un)}."
                    else -> "${r.nome} já está na lista (${qtdUn(r.quantidade, r.unidade)}).\n\n" +
                        "Como a unidade é outra, dá para trocar por $novo."
                })
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        r.comprado -> escolhido?.let { noCatalogo(it, quant, un, obs) } ?: nomeAvulso?.let { avulso(it, quant, un, obs) }
                        mesmaUn -> somar(r, quant)
                        else -> trocar(r, quant, un)
                    }
                    Toast(ctx, if (r.comprado) "Adicionado" else "Lista atualizada")
                    repetido = null
                    limpar()
                }) { Text(when { r.comprado -> "Adicionar"; mesmaUn -> "Somar à quantidade"; else -> "Trocar para $novo" }) }
            },
            dismissButton = { TextButton(onClick = { repetido = null }) { Text("Cancelar") } })
    }
}

/** Ao marcar como comprado: confirma unidade, quantidade e valor pago (já vem o último preço). */
@Composable
fun DialogoComprar(item: Item, porId: Map<String, Produto>, precos: Map<String, Double>, fechar: () -> Unit,
                   confirmar: (Double, Double, String, Double) -> Unit) {
    // comprou menos do que foi pedido (na mesma unidade): pergunta se o resto fica em aberto
    var faltou by remember { mutableStateOf(0L) }
    val padrao = porId[item.produtoId]?.unidade ?: item.unidade
    var un by remember { mutableStateOf(item.unidade) }
    var q by remember { mutableStateOf(centesimos(item.quantidade)) }
    var v by remember { mutableStateOf(centesimos(if (item.valorUnit > 0) item.valorUnit else precoSugerido(precos, item))) }
    var mexeuNoValor by remember { mutableStateOf(false) }
    val sugestao = precoSugerido(precos, item, un)
    AlertDialog(onDismissRequest = fechar,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconeProduto(item.nome, item.icone, item.categoria, porId[item.produtoId]?.iconePng, 36.dp,
                    Modifier.padding(end = 10.dp))
                Text(item.nome)
            }
        },
        text = {
            Column {
                Text("Comprou como?", fontSize = 13.sp, color = Color.DarkGray)
                EscolherUnidade(padrao, un, porId[item.produtoId]?.unidades.orEmpty()) { novo ->
                    un = novo
                    if (!mexeuNoValor) v = centesimos(precoSugerido(precos, item, novo))
                }
                CampoQuantidade(q, un, { q = it })
                CampoValor(v, { v = it; mexeuNoValor = true }, rotulo = rotuloValor(un),
                    ajuda = if (v > 0 && v == centesimos(sugestao)) "Último preço que você pagou" else "Pode deixar em branco")
                if (q > 0 && v > 0) Text("Total: ${moeda(q / 100.0 * v / 100.0)}", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val pedido = centesimos(item.quantidade)
                if (un == item.unidade && q in 1 until pedido) faltou = pedido - q
                else confirmar((q / 100.0).takeIf { it > 0 } ?: item.quantidade, v / 100.0, un, 0.0)
            }) {
                Text("Comprado")
            }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Cancelar") } })

    if (faltou > 0) {
        val resto = faltou / 100.0
        AlertDialog(onDismissRequest = { faltou = 0 },
            title = { Text("Faltou ${qtdUn(resto, un)}") },
            text = {
                Text("Pedido: ${qtdUn(item.quantidade, un)}. Comprado: ${qtdUn(q / 100.0, un)}.\n\n" +
                    "Deixar ${qtdUn(resto, un)} em aberto na lista, para comprar depois?")
            },
            confirmButton = {
                Button(onClick = { faltou = 0; confirmar(q / 100.0, v / 100.0, un, resto) }) {
                    Text("Deixar ${qtdUn(resto, un)} em aberto")
                }
            },
            dismissButton = {
                TextButton(onClick = { faltou = 0; confirmar(q / 100.0, v / 100.0, un, 0.0) }) { Text("Comprei só isso") }
            })
    }
}

@Composable
fun DialogoItem(item: Item, porId: Map<String, Produto>, precos: Map<String, Double>, fechar: () -> Unit,
                salvar: (Double, Double, String, String) -> Unit, remover: () -> Unit) {
    val padrao = porId[item.produtoId]?.unidade ?: item.unidade
    var un by remember { mutableStateOf(item.unidade) }
    var q by remember { mutableStateOf(centesimos(item.quantidade)) }
    var v by remember { mutableStateOf(centesimos(item.valorUnit)) }
    var obs by remember { mutableStateOf(item.obs) }
    val sugestao = precoSugerido(precos, item, un)
    AlertDialog(onDismissRequest = fechar,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconeProduto(item.nome, item.icone, item.categoria, porId[item.produtoId]?.iconePng, 36.dp,
                    Modifier.padding(end = 10.dp))
                Text(item.nome)
            }
        },
        text = {
            Column {
                EscolherUnidade(padrao, un, porId[item.produtoId]?.unidades.orEmpty()) { un = it }
                CampoQuantidade(q, un, { q = it })
                CampoValor(v, { v = it }, rotulo = rotuloValor(un),
                    ajuda = when {
                        item.comprado -> null
                        sugestao > 0 -> "Último que você pagou: ${moeda(sugestao)}"
                        else -> "Pode deixar em branco e colocar na hora de marcar"
                    })
                if (q > 0 && v > 0) Text("Total: ${moeda(q / 100.0 * v / 100.0)}", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(obs, { obs = it.take(80) }, label = { Text("Observação") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                TextButton(onClick = remover) { Text("Tirar da lista", color = VERMELHO) }
            }
        },
        confirmButton = {
            TextButton(onClick = { salvar((q / 100.0).takeIf { it > 0 } ?: item.quantidade, v / 100.0, un, obs) }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Cancelar") } })
}

// =====================================================================================
// Compartilhar por link

@Composable
fun TelaCompartilhar(id: String, contatos: List<Contato>, snack: SnackbarHostState, voltar: () -> Unit) {
    val ctx = LocalContext.current
    val l by remember(id) { Nuvem.lista(id) }.collectAsState(initial = null)
    var tirar by remember { mutableStateOf<String?>(null) }
    var trocar by remember { mutableStateOf(false) }
    var escolherPessoas by remember { mutableStateOf(false) }
    val lista = l
    Scaffold(topBar = { Barra("Compartilhar", voltar) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        if (lista == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val souDono = lista.dono == Nuvem.uid
        val link = Config.linkConvite(lista.id, lista.codigo)
        val mensagem = "Vamos usar a lista \"${lista.nome}\" juntos no app Lista de Compras. Toque no link para entrar:\n$link\n\n" +
            "Se ainda não tiver o app, a página mostra como baixar."
        val disponiveis = contatos.filter { !it.removido && it.uid !in lista.membros }
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Text(lista.nome, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (souDono && disponiveis.isNotEmpty()) {
                Button(onClick = { escolherPessoas = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Icon(Icons.Default.Add, null, Modifier.padding(end = 8.dp)); Text("Adicionar pessoa")
                }
                Text("Para quem já participou de uma lista com você: entra direto, sem link.",
                    fontSize = 12.sp, color = Color.Gray)
                Spacer(Modifier.height(12.dp))
                Text("Pessoa nova? Mande o link:", fontWeight = FontWeight.Bold)
            }
            Text("Mande o link para uma pessoa ou para um grupo do WhatsApp. Quem tocar no link entra na lista " +
                "e vê as mesmas coisas que você, na hora. Não precisa de e-mail nem de cadastro.",
                color = Color.DarkGray, modifier = Modifier.padding(vertical = 8.dp))
            Button(onClick = { compartilhar(ctx, mensagem, "com.whatsapp") }, modifier = Modifier.fillMaxWidth()) {
                Text("Mandar pelo WhatsApp")
            }
            OutlinedButton(onClick = { compartilhar(ctx, mensagem, null) }, modifier = Modifier.fillMaxWidth()) {
                Text("Mandar por outro app")
            }
            TextButton(onClick = {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("link", link))
                Toast(ctx, "Link copiado")
            }) { Text("Copiar o link") }
            Text("Atenção: quem receber o link encaminhado também consegue entrar.", fontSize = 12.sp, color = Color.Gray)

            Spacer(Modifier.height(20.dp))
            Text("Quem participa (${lista.membros.size})", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            lista.membros.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Person, null, Modifier.padding(end = 10.dp))
                    Text(lista.nomeDe(m) + (if (m == Nuvem.uid) " (você)" else "") + (if (m == lista.dono) " • criou a lista" else ""),
                        Modifier.weight(1f))
                    if (souDono && m != Nuvem.uid) TextButton(onClick = { tirar = m }) { Text("Tirar", color = VERMELHO) }
                }
                HorizontalDivider()
            }
            if (souDono) {
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { trocar = true }) { Text("Gerar link novo") }
                Text("O link antigo para de funcionar. Quem já entrou continua na lista.", fontSize = 12.sp, color = Color.Gray)
            }
        }
        tirar?.let { m ->
            Confirmar("Tirar da lista", "${lista.nomeDe(m)} deixa de ver esta lista. Se o link continuar o mesmo, " +
                "a pessoa consegue entrar de novo: depois, gere um link novo.", { tirar = null }) {
                tirar = null; Nuvem.removerMembro(lista, m)
            }
        }
        if (trocar) Confirmar("Gerar link novo", "O link que você já mandou vai parar de funcionar.", { trocar = false }) {
            trocar = false; Nuvem.trocarCodigo(lista)
        }
        if (escolherPessoas) {
            var marcados by remember { mutableStateOf(setOf<String>()) }
            AlertDialog(onDismissRequest = { escolherPessoas = false },
                title = { Text("Adicionar pessoa") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        disponiveis.forEach { c ->
                            LinhaPessoa(c, c.uid in marcados, { m -> marcados = if (m) marcados + c.uid else marcados - c.uid })
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = marcados.isNotEmpty(), onClick = {
                        escolherPessoas = false
                        Nuvem.adicionarPessoas(lista, disponiveis.filter { it.uid in marcados })
                        Toast(ctx, "Pronto: a lista já aparece para essas pessoas")
                    }) { Text("Adicionar") }
                },
                dismissButton = { TextButton(onClick = { escolherPessoas = false }) { Text("Cancelar") } })
        }
    }
}

fun compartilhar(ctx: Context, texto: String, pacote: String?) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto)
    if (pacote != null) {
        try { ctx.startActivity(Intent(i).setPackage(pacote)); return } catch (_: ActivityNotFoundException) { }
    }
    ctx.startActivity(Intent.createChooser(i, "Mandar o link"))
}

// =====================================================================================
// Configurações

@Composable
fun TelaConfig(listas: List<Lista>, contatos: List<Contato>, snack: SnackbarHostState, procurarAtualizacao: () -> Unit,
               saiu: () -> Unit, voltar: () -> Unit) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var nome by remember { mutableStateOf(Nuvem.nome(ctx)) }
    var temGoogle by remember { mutableStateOf(Nuvem.temContaGoogle) }
    var jaUsada by remember { mutableStateOf<ContaGoogle.JaUsada?>(null) }
    var excluir by remember { mutableStateOf(0) }
    var ocupado by remember { mutableStateOf(false) }
    var tirarContato by remember { mutableStateOf<Contato?>(null) }
    var indicar by remember { mutableStateOf(false) }
    val pessoas = contatos.filter { !it.removido }

    Scaffold(topBar = { Barra("Configurações", voltar) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("Seu nome", fontWeight = FontWeight.Bold)
            OutlinedTextField(nome, { nome = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Como você aparece nas listas compartilhadas") })
            TextButton(enabled = nome.isNotBlank() && nome.trim() != Nuvem.nome(ctx), onClick = {
                Nuvem.salvarNome(ctx, nome.trim(), listas); Toast(ctx, "Nome salvo")
            }) { Text("Salvar nome") }

            Spacer(Modifier.height(16.dp))
            Text("Conta", fontWeight = FontWeight.Bold)
            if (temGoogle) {
                Text("Conta Google ligada: ${Nuvem.emailGoogle}")
                Text("Num celular novo, é só entrar com essa conta para ver as suas listas.", fontSize = 13.sp, color = Color.Gray)
            } else {
                Text("Sem conta: as suas listas ficam ligadas a este celular.", fontSize = 14.sp)
                Text("Se trocar de celular ou desinstalar o app, você perde o acesso. Para não perder, ligue uma conta Google.",
                    fontSize = 13.sp, color = Color.Gray)
                Button(enabled = !ocupado, modifier = Modifier.padding(top = 6.dp), onClick = {
                    ocupado = true
                    escopo.launch {
                        try { ContaGoogle.ligar(ctx.activity()); temGoogle = true; snack.showSnackbar("Conta Google ligada.") }
                        catch (e: ContaGoogle.JaUsada) { jaUsada = e }
                        catch (e: Exception) { snack.showSnackbar(e.message ?: "Não deu para ligar a conta.") }
                        finally { ocupado = false }
                    }
                }) { Text("Ligar conta Google") }
            }

            Spacer(Modifier.height(16.dp))
            Text("Pessoas", fontWeight = FontWeight.Bold)
            if (pessoas.isEmpty()) Text("Quem participar de uma lista com você aparece aqui.", fontSize = 13.sp, color = Color.Gray)
            else {
                Text("Toque na ⭐ para compartilhar sempre: a pessoa já vem marcada em toda lista nova.",
                    fontSize = 13.sp, color = Color.Gray)
                pessoas.forEach { c ->
                    LinhaPessoa(c, null) {
                        IconButton(onClick = { tirarContato = c }) { Icon(Icons.Default.Close, "Tirar dos contatos", tint = Color.Gray) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("App", fontWeight = FontWeight.Bold)
            Text("Versão ${BuildConfig.VERSION_NAME} • ${Config.textoAmbiente()}")
            OutlinedButton(onClick = procurarAtualizacao) { Text("Procurar atualização") }
            OutlinedButton(onClick = { indicar = true }) { Text("Indicar o app (QR Code)") }
            TextButton(onClick = { abrir(ctx, Config.PRIVACIDADE) }) { Text("Política de privacidade") }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            TextButton(enabled = !ocupado, onClick = { excluir = 1 }) { Text("Excluir minha conta e meus dados", color = VERMELHO) }
            Text("Apaga as listas que você criou, tira você das listas dos outros e apaga seus dados. Não dá para desfazer.",
                fontSize = 12.sp, color = Color.Gray)
            if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }

    if (indicar) DialogoIndicar { indicar = false }
    tirarContato?.let { c ->
        Confirmar("Tirar ${c.nome}", "${c.nome} sai da sua lista de pessoas e não aparece mais ao criar listas. " +
            "As listas que vocês já têm juntos continuam como estão.", { tirarContato = null }) {
            tirarContato = null; Nuvem.tirarContato(c)
        }
    }
    jaUsada?.let { e ->
        Confirmar("Conta já usada", "Essa conta Google já tem listas no app (de outro celular ou de antes).\n\n" +
            "Entrar com ela? As listas que você criou neste celular sem conta ficam para trás.", { jaUsada = null }) {
            jaUsada = null
            escopo.launch {
                try { ContaGoogle.entrarCom(e.credencial); temGoogle = true; snack.showSnackbar("Entrou com a conta Google.") }
                catch (x: Exception) { snack.showSnackbar(x.message ?: "Não deu para entrar.") }
            }
        }
    }
    if (excluir == 1) Confirmar("Excluir conta", "Tem certeza? Suas listas e seus dados vão ser apagados.", { excluir = 0 }) { excluir = 2 }
    if (excluir == 2) Confirmar("Última confirmação", "Excluir tudo agora? Não dá para desfazer.", { excluir = 0 }) {
        excluir = 0
        ocupado = true
        escopo.launch {
            try { Nuvem.excluirConta(ctx); saiu() }
            catch (e: FirebaseAuthRecentLoginRequiredException) {
                snack.showSnackbar("Por segurança, saia e entre de novo com a conta Google, e repita a exclusão.")
            }
            catch (e: Exception) { snack.showSnackbar(e.message ?: "Não deu para excluir. Confira a internet.") }
            finally { ocupado = false }
        }
    }
}

// =====================================================================================
// Diálogos e utilidades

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

fun Toast(ctx: Context, txt: String) = android.widget.Toast.makeText(ctx, txt, android.widget.Toast.LENGTH_SHORT).show()

fun abrir(ctx: Context, url: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { }
}

@Composable
fun DialogoAtualizacao(a: Atualizacao, fechar: () -> Unit) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var progresso by remember { mutableStateOf<Float?>(null) }
    var erro by remember { mutableStateOf<String?>(null) }
    val jaBaixada = a.arquivo?.exists() == true
    AlertDialog(onDismissRequest = { if (progresso == null) { Updater.adiada = a.versao; fechar() } },
        title = { Text("Versão nova: ${a.versao}") },
        text = {
            Column {
                Text(a.notas.take(500).ifEmpty { "Tem uma versão nova do app." })
                if (jaBaixada) Text("Já está baixada. É só tocar em Instalar.", fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp))
                progresso?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) }
                erro?.let { Text(it, color = VERMELHO) }
            }
        },
        confirmButton = {
            TextButton(enabled = progresso == null, onClick = {
                erro = null
                val pronto = a.arquivo
                if (pronto != null && pronto.exists()) {
                    if (!Updater.instalar(ctx, pronto)) erro = "Libere \"instalar apps desconhecidos\" e toque em Instalar de novo."
                } else {
                    progresso = 0f
                    escopo.launch {
                        try {
                            val arq = Updater.baixar(ctx, a) { p -> progresso = p }
                            if (!Updater.instalar(ctx, arq)) erro = "Libere \"instalar apps desconhecidos\" e toque em Atualizar de novo."
                            progresso = null
                        } catch (e: Exception) { erro = e.message; progresso = null }
                    }
                }
            }) { Text(if (jaBaixada) "Instalar" else "Atualizar") }
        },
        dismissButton = { TextButton(onClick = { Updater.adiada = a.versao; fechar() }) { Text("Depois") } })
}
