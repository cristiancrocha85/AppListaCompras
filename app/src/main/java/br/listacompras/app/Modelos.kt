package br.listacompras.app

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot

/*
 * Estrutura no Firestore (as regras de segurança estão em firebase/firestore.rules):
 *
 *  produtos/{id}                 catálogo mantido pelo administrador (o app só lê)
 *  sugestoes/{id}                nome de produto que o usuário adicionou fora do catálogo
 *  usuarios/{uid}/precos/{chave} último preço que o próprio usuário pagou
 *  listas/{id}                   nome, dono, membros (uids), nomes {uid: nome}, codigo (do link),
 *                                situacao (aberta | concluida | parcial), datas
 *  listas/{id}/itens/{id}        produto, quantidade, valor, comprado, quem comprou
 *  usuarios/{uid}/contatos/{uid} pessoas que já participaram de uma lista comigo (nome, sempre, removido)
 */

val CATEGORIAS_PADRAO = listOf("Hortifrúti", "Padaria", "Carnes", "Frios", "Laticínios", "Mercearia", "Bebidas",
    "Congelados", "Higiene", "Limpeza", "Pet", "Outros")   // na ordem mais comum dos corredores

/** Ordem das seções (corredores). O administrador muda pelo software do PC (config/categorias). */
object Categorias { @Volatile var ordem: List<String> = CATEGORIAS_PADRAO }
val CATEGORIAS: List<String> get() = Categorias.ordem

/** Pessoa que já participou de alguma lista comigo. [sempre] = entra em toda lista nova. */
data class Contato(val uid: String, val nome: String, val sempre: Boolean, val removido: Boolean)

fun DocumentSnapshot.paraContato() = Contato(id, txt("nome").ifBlank { "Alguém" }, getBoolean("sempre") == true,
    getBoolean("removido") == true)

data class Produto(
    val id: String, val nome: String, val categoria: String, val unidade: String,
    val icone: String, val iconePng: String,
    val apelidos: List<String> = emptyList(),   // outros nomes para a busca ("refri")
    val unidades: List<String> = emptyList(),   // unidades que o app oferece (vazio = as de sempre)
)

data class Lista(
    val id: String, val nome: String, val dono: String, val membros: List<String>,
    val nomes: Map<String, String>, val codigo: String, val situacao: String,
    val criadaEm: Timestamp?, val encerradaEm: Timestamp?, val encerradaPor: String,
    val faltaram: Int = 0,
    val orcamento: Double = 0.0,
) {
    val aberta get() = situacao == SITUACAO_ABERTA
    val parcial get() = situacao == SITUACAO_PARCIAL
    fun nomeDe(uid: String) = nomes[uid]?.ifBlank { null } ?: "Alguém"

    companion object {
        const val SITUACAO_ABERTA = "aberta"
        const val SITUACAO_CONCLUIDA = "concluida"
        const val SITUACAO_PARCIAL = "parcial"
    }
}

data class Item(
    val id: String, val produtoId: String, val nome: String, val categoria: String, val unidade: String,
    val icone: String, val quantidade: Double, val valorUnit: Double, val comprado: Boolean,
    val compradoPor: String, val avulso: Boolean, val criadoEm: Timestamp?,
    val obs: String = "",   // observação: "sem lactose", "marca X"
) {
    val subtotal get() = quantidade * valorUnit
    /** Chave do produto para o "último preço pago". */
    val chavePreco get() = produtoId.ifBlank { slug(nome) }
    /** Último preço guardado por unidade de compra (o fardo tem preço diferente da unidade). */
    fun chavePrecoEm(un: String) = chavePreco + "__" + slug(un)
}

private fun DocumentSnapshot.txt(c: String) = getString(c) ?: ""
private fun DocumentSnapshot.num(c: String) = (get(c) as? Number)?.toDouble() ?: 0.0

@Suppress("UNCHECKED_CAST")
fun DocumentSnapshot.paraProduto() = Produto(id, txt("nome"), txt("categoria").ifBlank { "Outros" },
    txt("unidade").ifBlank { "un" }, txt("icone"), txt("iconePng"),
    (get("apelidos") as? List<String>).orEmpty(), (get("unidades") as? List<String>).orEmpty())

/** Produtos que entraram no catálogo (o software do PC grava em config/catalogo). */
data class Novidades(val novos: List<Pair<String, Long>>, val em: Long) {
    /** Nomes que entraram depois de [desde] (milissegundos). */
    fun depoisDe(desde: Long) = novos.filter { it.second > desde }.map { it.first }.distinct()
}

@Suppress("UNCHECKED_CAST")
fun DocumentSnapshot.paraNovidades(): Novidades {
    val l = (get("novos") as? List<Map<String, Any?>>).orEmpty().mapNotNull { m ->
        val n = m["nome"] as? String ?: return@mapNotNull null
        n to ((m["em"] as? Timestamp)?.toDate()?.time ?: 0L)
    }
    return Novidades(l, getTimestamp("novosEm")?.toDate()?.time ?: 0L)
}

/** "Picanha, Alcatra, Filé mignon e mais 20" */
fun resumoNomes(nomes: List<String>, max: Int = 3) =
    if (nomes.size <= max) nomes.joinToString(", ") else nomes.take(max).joinToString(", ") + " e mais ${nomes.size - max}"

/** Aviso que o administrador publica para aparecer no topo do app. */
data class Aviso(val texto: String, val ativo: Boolean)

@Suppress("UNCHECKED_CAST")
fun DocumentSnapshot.paraLista() = Lista(id, txt("nome"), txt("dono"),
    (get("membros") as? List<String>) ?: emptyList(), (get("nomes") as? Map<String, String>) ?: emptyMap(),
    txt("codigo"), txt("situacao").ifBlank { Lista.SITUACAO_ABERTA }, getTimestamp("criadaEm"),
    getTimestamp("encerradaEm"), txt("encerradaPor"), num("faltaram").toInt(), num("orcamento"))

fun DocumentSnapshot.paraItem() = Item(id, txt("produtoId"), txt("nome"), txt("categoria").ifBlank { "Outros" },
    txt("unidade").ifBlank { "un" }, txt("icone"), num("quantidade").takeIf { it > 0 } ?: 1.0, num("valorUnit"),
    getBoolean("comprado") == true, txt("compradoPor"), getBoolean("avulso") == true, getTimestamp("criadoEm"),
    txt("obs"))

/** Unidades que a pessoa pode escolher ao adicionar/comprar (a do catálogo vem primeiro). */
val UNIDADES_COMPRA = listOf("un", "pct", "kg", "L", "fardo", "cx", "dz", "g", "ml")

fun unidadesPara(padrao: String, doProduto: List<String> = emptyList()) =
    (listOf(padrao) + doProduto.ifEmpty { UNIDADES_COMPRA.take(5) }).distinct()

/** "2 fardos", "1 fardo", "3 pct", "1,50 kg" */
fun qtdUn(q: Double, un: String): String {
    val n = qtd(q)
    return if (un == "fardo" && q != 1.0) "$n fardos" else "$n $un"
}

/** Último preço pago desta unidade (ou o antigo, de antes de existir a unidade na chave). */
fun precoSugerido(precos: Map<String, Double>, item: Item, un: String = item.unidade): Double =
    precos[item.chavePrecoEm(un)] ?: (if (un == item.unidade) precos[item.chavePreco] else null) ?: 0.0

/** "Papel higiênico" -> "papel_higienico" (mesma regra do PC e dos nomes das figuras). */
fun slug(txt: String?): String = java.text.Normalizer.normalize(txt ?: "", java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

/** Para ordenar sem os acentos atrapalharem ("Água" fica no A). */
fun chaveOrdem(txt: String) = slug(txt)
