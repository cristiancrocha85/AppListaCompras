package br.listacompras.app

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

/*
 * Tudo o que o app lê e grava no Firebase.
 *
 * O Firestore guarda uma cópia no celular: o app funciona sem internet e manda as alterações
 * quando a conexão volta. Por isso as gravações do dia a dia NÃO esperam o servidor
 * (a tela já mostra a mudança na hora); só esperam as ações que precisam do servidor,
 * como entrar numa lista pelo link ou excluir a conta.
 */
object Nuvem {
    private val auth get() = Firebase.auth
    private val db get() = Firebase.firestore

    val usuario: FirebaseUser? get() = auth.currentUser
    val uid: String get() = auth.currentUser?.uid ?: ""
    val temContaGoogle get() = auth.currentUser?.providerData?.any { it.providerId == "google.com" } == true
    val emailGoogle get() = auth.currentUser?.providerData?.firstOrNull { it.providerId == "google.com" }?.email ?: ""

    // ---------------------------------------------------------------- nome (fica neste celular)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lista", Context.MODE_PRIVATE)
    fun nome(ctx: Context) = prefs(ctx).getString("nome", "") ?: ""

    fun salvarNome(ctx: Context, nome: String, listas: List<Lista>) {
        prefs(ctx).edit().putString("nome", nome).apply()
        // atualiza como o nome aparece nas listas de que a pessoa participa
        listas.filter { it.nomes[uid] != nome }.forEach { db.collection("listas").document(it.id).update("nomes.$uid", nome) }
    }

    // ---------------------------------------------------------------- entrar e sair
    suspend fun entrarSemConta(ctx: Context, nome: String) {
        auth.signInAnonymously().await()
        prefs(ctx).edit().putString("nome", nome).apply()
    }

    fun sair(ctx: Context) {
        auth.signOut()
        prefs(ctx).edit().clear().apply()
    }

    // ---------------------------------------------------------------- leitura (fluxos ao vivo)
    /*
     * Logo depois de criar uma lista, o servidor ainda não a conhece e a regra de segurança
     * pode recusar a leitura por um instante. Por isso, em caso de erro, o app tenta de novo
     * algumas vezes antes de concluir que a pessoa não participa mais.
     */
    private fun <T> Flow<T>.tentarDeNovo(fim: T): Flow<T> =
        retryWhen { _, tentativa -> if (tentativa < 4) { delay(1000L * (tentativa + 1)); true } else false }
            .catch { emit(fim) }

    private fun <T> Query.fluxo(vazio: T, conv: (com.google.firebase.firestore.QuerySnapshot) -> T): Flow<T> = callbackFlow {
        val reg: ListenerRegistration = addSnapshotListener { s, e ->
            if (e != null) close(e) else if (s != null) trySend(conv(s))
        }
        awaitClose { reg.remove() }
    }.tentarDeNovo(vazio)

    private fun <T> DocumentReference.fluxo(conv: (com.google.firebase.firestore.DocumentSnapshot) -> T?): Flow<T?> = callbackFlow {
        val reg = addSnapshotListener { s, e ->
            // erro de permissão (repetido) = a pessoa saiu ou foi tirada da lista
            if (e != null) close(e) else if (s == null || !s.exists()) trySend(null) else trySend(conv(s))
        }
        awaitClose { reg.remove() }
    }.tentarDeNovo(null)

    fun produtos(): Flow<List<Produto>> =
        db.collection("produtos").fluxo(emptyList()) { s -> s.documents.map { it.paraProduto() }.sortedBy { chaveOrdem(it.nome) } }

    fun minhasListas(): Flow<List<Lista>> =
        db.collection("listas").whereArrayContains("membros", uid).fluxo(emptyList()) { s -> s.documents.map { it.paraLista() } }

    fun lista(id: String): Flow<Lista?> = db.collection("listas").document(id).fluxo { it.paraLista() }

    fun itens(listaId: String): Flow<List<Item>> =
        db.collection("listas").document(listaId).collection("itens").fluxo(emptyList()) { s -> s.documents.map { it.paraItem() } }

    fun meusPrecos(): Flow<Map<String, Double>> =
        db.collection("usuarios").document(uid).collection("precos").fluxo(emptyMap()) { s ->
            s.documents.associate { it.id to ((it.get("valor") as? Number)?.toDouble() ?: 0.0) }
        }

    // ---------------------------------------------------------------- aviso e uso
    fun aviso(): Flow<Aviso?> = db.collection("config").document("aviso").fluxo {
        Aviso(it.getString("texto").orEmpty(), it.getBoolean("ativo") == true)
    }

    fun novidades(): Flow<Novidades?> = db.collection("config").document("catalogo").fluxo { it.paraNovidades() }

    /** Uma vez por dia guarda só a versão do app e o dia (para o painel do administrador contar). */
    fun registrarUso(ctx: Context) {
        if (uid.isBlank()) return
        val hoje = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date())
        if (prefs(ctx).getString("usoEm", "") == hoje) return
        prefs(ctx).edit().putString("usoEm", hoje).apply()
        db.collection("usuarios").document(uid).set(mapOf("appVersao" to BuildConfig.VERSION_NAME,
            "vistoEm" to FieldValue.serverTimestamp()), SetOptions.merge())
    }

    // ---------------------------------------------------------------- contatos
    private fun contatosRef() = db.collection("usuarios").document(uid).collection("contatos")

    fun contatos(): Flow<List<Contato>> =
        contatosRef().fluxo(emptyList()) { s -> s.documents.map { it.paraContato() }.sortedBy { chaveOrdem(it.nome) } }

    /**
     * Guarda como contato todo mundo que está nas minhas listas (e atualiza o nome).
     * Quem eu tirei dos contatos ("removido") não volta sozinho.
     */
    fun lembrarPessoas(listas: List<Lista>, atuais: List<Contato>) {
        if (uid.isBlank()) return
        val porUid = atuais.associateBy { it.uid }
        val vistos = mutableMapOf<String, String>()
        listas.forEach { l -> l.membros.filter { it != uid }.forEach { m -> vistos[m] = l.nomeDe(m) } }
        vistos.forEach { (m, nome) ->
            val c = porUid[m]
            if (c == null) contatosRef().document(m).set(mapOf("nome" to nome), SetOptions.merge())
            else if (!c.removido && c.nome != nome && nome != "Alguém") contatosRef().document(m).update("nome", nome)
        }
    }

    fun marcarSempre(c: Contato, sempre: Boolean) {
        contatosRef().document(c.uid).update("sempre", sempre)
    }

    fun tirarContato(c: Contato) {
        contatosRef().document(c.uid).update(mapOf("removido" to true, "sempre" to false))
    }

    /** Dono: coloca contatos direto na lista (sem link). Aparece na hora para a pessoa. */
    fun adicionarPessoas(lista: Lista, pessoas: List<Contato>) {
        if (pessoas.isEmpty()) return
        val dados = mutableMapOf<String, Any>("membros" to FieldValue.arrayUnion(*pessoas.map { it.uid }.toTypedArray()),
            "atualizadaEm" to Timestamp.now())
        pessoas.forEach { dados["nomes.${it.uid}"] = it.nome }
        db.collection("listas").document(lista.id).update(dados)
    }

    // ---------------------------------------------------------------- listas
    private val aleatorio = SecureRandom()
    private fun novoCodigo(): String {
        val letras = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..24).map { letras[aleatorio.nextInt(letras.length)] }.joinToString("")
    }

    private fun dadosNovaLista(ctx: Context, nome: String, pessoas: List<Contato> = emptyList()) = hashMapOf(
        "nome" to nome, "dono" to uid, "membros" to listOf(uid) + pessoas.map { it.uid }.filter { it != uid }.distinct(),
        "nomes" to (pessoas.associate { it.uid to it.nome } + (uid to nome(ctx))),
        "codigo" to novoCodigo(), "situacao" to Lista.SITUACAO_ABERTA, "criadaEm" to Timestamp.now(),
        "atualizadaEm" to Timestamp.now())

    /** Cria uma lista vazia, já com as pessoas escolhidas, e devolve o id (não espera a internet). */
    fun criarLista(ctx: Context, nome: String, pessoas: List<Contato> = emptyList()): String {
        val ref = db.collection("listas").document()
        ref.set(dadosNovaLista(ctx, nome, pessoas))
        return ref.id
    }

    fun renomear(lista: Lista, nome: String) {
        db.collection("listas").document(lista.id).update(mapOf("nome" to nome, "atualizadaEm" to Timestamp.now()))
    }

    /**
     * Nova lista a partir de outra, com os itens sem marcar e valor zerado.
     * A lista antiga continua igual (com os valores da compra).
     * Se eu era o dono da antiga, a nova vai para as mesmas pessoas.
     */
    fun copiarLista(ctx: Context, origem: Lista, itens: List<Item>, nome: String): String {
        val ref = db.collection("listas").document()
        val lote = db.batch()
        lote.set(ref, dadosNovaLista(ctx, nome))
        itens.forEach { i ->
            lote.set(ref.collection("itens").document(), dadosItem(i.produtoId, i.nome, i.categoria, i.unidade,
                i.icone, i.quantidade, 0.0, i.avulso, i.obs))
        }
        lote.commit()
        if (origem.dono == uid && origem.membros.size > 1) {
            ref.update(mapOf("membros" to listOf(uid) + (origem.membros.distinct() - uid),
                "nomes" to origem.nomes + (uid to nome(ctx))))
        }
        return ref.id
    }

    /** Fecha a compra. Os itens não comprados ficam com valor zero. */
    fun encerrar(lista: Lista, itens: List<Item>) {
        val ref = db.collection("listas").document(lista.id)
        val lote = db.batch()
        val parcial = itens.any { !it.comprado }
        itens.filter { !it.comprado && it.valorUnit != 0.0 }.forEach {
            lote.update(ref.collection("itens").document(it.id), "valorUnit", 0.0)
        }
        lote.update(ref, mapOf(
            "faltaram" to itens.count { !it.comprado },
            "situacao" to if (parcial) Lista.SITUACAO_PARCIAL else Lista.SITUACAO_CONCLUIDA,
            "encerradaEm" to Timestamp.now(), "encerradaPor" to uid, "atualizadaEm" to Timestamp.now()))
        lote.commit()
    }

    /**
     * Volta a lista para "aberta" (por exemplo, para continuar uma compra parcial).
     * Os itens comprados continuam marcados, com o valor pago; os que faltaram estão com R$ 0,00.
     */
    fun reabrir(lista: Lista) {
        db.collection("listas").document(lista.id).update(mapOf("situacao" to Lista.SITUACAO_ABERTA, "faltaram" to 0,
            "encerradaEm" to FieldValue.delete(), "encerradaPor" to FieldValue.delete(), "atualizadaEm" to Timestamp.now()))
    }

    /** Dono: apaga a lista para todos. */
    suspend fun excluirLista(lista: Lista) {
        val ref = db.collection("listas").document(lista.id)
        val itens = ref.collection("itens").get().await()
        itens.documents.chunked(400).forEach { parte ->
            val lote = db.batch()
            parte.forEach { lote.delete(it.reference) }
            lote.commit().await()
        }
        ref.delete().await()
    }

    /** Membro: sai da lista (ela continua para os outros). */
    fun sairDaLista(lista: Lista) {
        db.collection("listas").document(lista.id).update("membros", FieldValue.arrayRemove(uid))
    }

    // ---------------------------------------------------------------- convite por link
    /** Dono: gera um link novo. O antigo para de funcionar. */
    fun trocarCodigo(lista: Lista) {
        db.collection("listas").document(lista.id).update("codigo", novoCodigo())
    }

    /** Dono: tira alguém da lista. */
    fun removerMembro(lista: Lista, quem: String) {
        db.collection("listas").document(lista.id).update("membros", FieldValue.arrayRemove(quem))
    }

    /** Entra numa lista pelo link. Precisa de internet. */
    suspend fun entrarPeloLink(ctx: Context, listaId: String, codigo: String) {
        val ref = db.collection("listas").document(listaId)
        try { // já participa? (só quem participa consegue ler)
            if (ref.get().await().exists()) return
        } catch (_: FirebaseFirestoreException) { }
        try {
            ref.update(mapOf("membros" to FieldValue.arrayUnion(uid), "nomes.$uid" to nome(ctx),
                "entrouCom" to codigo)).await()
        } catch (e: FirebaseFirestoreException) {
            throw ErroApp(when (e.code) {
                FirebaseFirestoreException.Code.NOT_FOUND -> "Essa lista não existe mais."
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Link inválido ou já trocado pelo dono da lista. Peça um link novo."
                FirebaseFirestoreException.Code.UNAVAILABLE -> "Sem internet. Tente de novo quando conectar."
                else -> e.message ?: "Não deu para entrar na lista."
            })
        }
    }

    // ---------------------------------------------------------------- itens
    private fun dadosItem(produtoId: String, nome: String, categoria: String, unidade: String, icone: String,
                          quantidade: Double, valor: Double, avulso: Boolean, obs: String = "") = hashMapOf<String, Any>(
        "produtoId" to produtoId, "nome" to nome, "categoria" to categoria, "unidade" to unidade, "icone" to icone,
        "quantidade" to quantidade, "valorUnit" to valor, "comprado" to false, "compradoPor" to "",
        "avulso" to avulso, "criadoEm" to Timestamp.now(), "obs" to obs.trim())

    /** Desfazer: põe o item de volta exatamente como estava. */
    fun restaurarItem(listaId: String, i: Item) {
        val d = dadosItem(i.produtoId, i.nome, i.categoria, i.unidade, i.icone, i.quantidade, i.valorUnit, i.avulso, i.obs)
        d["comprado"] = i.comprado; d["compradoPor"] = i.compradoPor
        i.criadoEm?.let { d["criadoEm"] = it }
        db.collection("listas").document(listaId).collection("itens").document(i.id).set(d)
    }

    fun definirOrcamento(lista: Lista, valor: Double) {
        db.collection("listas").document(lista.id).update(mapOf("orcamento" to valor, "atualizadaEm" to Timestamp.now()))
    }

    /** Produtos que eu mais adiciono (só meus): ids, do mais para o menos. */
    fun frequentes(): Flow<List<String>> = db.collection("usuarios").document(uid).collection("frequentes")
        .orderBy("vezes", Query.Direction.DESCENDING).limit(15)
        .fluxo(emptyList()) { s -> s.documents.map { it.id } }

    /** Ordem das seções definida pelo administrador (null = a de sempre). */
    @Suppress("UNCHECKED_CAST")
    fun categorias(): Flow<List<String>?> = db.collection("config").document("categorias").fluxo {
        (it.get("lista") as? List<String>)?.filter { c -> c.isNotBlank() }?.takeIf { l -> l.isNotEmpty() }
    }

    fun adicionarItem(listaId: String, p: Produto, quantidade: Double, valor: Double, unidade: String = p.unidade,
                      obs: String = "") {
        db.collection("listas").document(listaId).collection("itens").document()
            .set(dadosItem(p.id, p.nome, p.categoria, unidade, p.icone, quantidade, valor, false, obs))
        // "você sempre compra": contagem só minha
        db.collection("usuarios").document(uid).collection("frequentes").document(p.id)
            .set(mapOf("vezes" to FieldValue.increment(1)), SetOptions.merge())
        // só conta quantas vezes o produto foi adicionado (sem dizer por quem), para o painel do administrador
        db.collection("contagens").document(p.id).set(mapOf("vezes" to FieldValue.increment(1)), SetOptions.merge())
    }

    /** Produto fora do catálogo: entra só nesta lista e vira sugestão para o administrador. */
    fun adicionarAvulso(listaId: String, nome: String, quantidade: Double, valor: Double, unidade: String = "un",
                        obs: String = "") {
        db.collection("listas").document(listaId).collection("itens").document()
            .set(dadosItem("", nome, "Outros", unidade, "", quantidade, valor, true, obs))
        db.collection("sugestoes").add(mapOf("nome" to nome.take(60), "criadaEm" to Timestamp.now()))
    }

    fun alterarItem(listaId: String, item: Item, quantidade: Double, valor: Double, unidade: String = item.unidade,
                    obs: String = item.obs) {
        db.collection("listas").document(listaId).collection("itens").document(item.id)
            .update(mapOf("quantidade" to quantidade, "valorUnit" to valor, "unidade" to unidade, "obs" to obs.trim()))
        if (item.comprado && valor > 0) salvarPreco(item.chavePrecoEm(unidade), valor)
    }

    /** Produto repetido: soma na quantidade do item que já está na lista. */
    fun somarQuantidade(listaId: String, item: Item, mais: Double) {
        db.collection("listas").document(listaId).collection("itens").document(item.id)
            .update("quantidade", FieldValue.increment(mais))
    }

    fun removerItem(listaId: String, item: Item) {
        db.collection("listas").document(listaId).collection("itens").document(item.id).delete()
    }

    /**
     * Marca como comprado (com a quantidade e o valor pagos) ou desmarca.
     * Se com isso todos os itens ficarem comprados, a lista fecha sozinha.
     * O valor pago vira o "último preço" do próprio usuário.
     */
    fun marcar(ctx: Context, lista: Lista, item: Item, comprado: Boolean, todos: List<Item>,
               quantidade: Double = item.quantidade, valor: Double = item.valorUnit, unidade: String = item.unidade,
               resto: Double = 0.0) {
        val ref = db.collection("listas").document(lista.id)
        val dados = mutableMapOf<String, Any>("comprado" to comprado, "compradoPor" to if (comprado) nome(ctx) else "")
        if (comprado) { dados["quantidade"] = quantidade; dados["valorUnit"] = valor; dados["unidade"] = unidade }
        ref.collection("itens").document(item.id).update(dados)
        if (comprado && valor > 0) salvarPreco(item.chavePrecoEm(unidade), valor)
        // comprou menos do que foi pedido e quer deixar o resto em aberto: vira um item novo, pendente
        if (comprado && resto > 0) {
            ref.collection("itens").document().set(dadosItem(item.produtoId, item.nome, item.categoria, unidade,
                item.icone, resto, 0.0, item.avulso, item.obs))
            return
        }
        val tudoComprado = todos.isNotEmpty() && todos.all { if (it.id == item.id) comprado else it.comprado }
        if (comprado && tudoComprado && lista.aberta) {
            ref.update(mapOf("situacao" to Lista.SITUACAO_CONCLUIDA, "encerradaEm" to Timestamp.now(),
                "encerradaPor" to uid, "atualizadaEm" to Timestamp.now()))
        }
    }

    private fun salvarPreco(chave: String, valor: Double) {
        if (chave.isBlank() || uid.isBlank()) return
        db.collection("usuarios").document(uid).collection("precos").document(chave)
            .set(mapOf("valor" to valor, "em" to Timestamp.now()))
    }

    // ---------------------------------------------------------------- excluir conta
    /** Apaga as listas que eu criei, me tira das listas dos outros, apaga meus preços e a conta. */
    suspend fun excluirConta(ctx: Context) {
        val eu = uid
        val listas = db.collection("listas").whereArrayContains("membros", eu).get().await()
        for (d in listas.documents) {
            val l = d.paraLista()
            if (l.dono == eu) excluirLista(l)
            else d.reference.update("membros", FieldValue.arrayRemove(eu)).await()
        }
        for (sub in listOf("precos", "contatos")) {
            val docs = db.collection("usuarios").document(eu).collection(sub).get().await()
            docs.documents.chunked(400).forEach { parte ->
                val lote = db.batch()
                parte.forEach { lote.delete(it.reference) }
                lote.commit().await()
            }
        }
        auth.currentUser?.delete()?.await()
        sair(ctx)
    }
}
