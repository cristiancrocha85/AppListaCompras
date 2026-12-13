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

val CATEGORIAS = listOf("Hortifrúti", "Padaria", "Carnes", "Laticínios", "Mercearia", "Bebidas",
    "Congelados", "Higiene", "Limpeza", "Pet", "Outros")   // na ordem mais comum dos corredores

/** Pessoa que já participou de alguma lista comigo. [sempre] = entra em toda lista nova. */
data class Contato(val uid: String, val nome: String, val sempre: Boolean, val removido: Boolean)

fun DocumentSnapshot.paraContato() = Contato(id, txt("nome").ifBlank { "Alguém" }, getBoolean("sempre") == true,
    getBoolean("removido") == true)

data class Produto(
    val id: String, val nome: String, val categoria: String, val unidade: String,
    val icone: String, val iconePng: String,
)

data class Lista(
    val id: String, val nome: String, val dono: String, val membros: List<String>,
    val nomes: Map<String, String>, val codigo: String, val situacao: String,
    val criadaEm: Timestamp?, val encerradaEm: Timestamp?, val encerradaPor: String,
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
) {
    val subtotal get() = quantidade * valorUnit
    /** Chave do produto para o "último preço pago". */
    val chavePreco get() = produtoId.ifBlank { slug(nome) }
}

private fun DocumentSnapshot.txt(c: String) = getString(c) ?: ""
private fun DocumentSnapshot.num(c: String) = (get(c) as? Number)?.toDouble() ?: 0.0

fun DocumentSnapshot.paraProduto() = Produto(id, txt("nome"), txt("categoria").ifBlank { "Outros" },
    txt("unidade").ifBlank { "un" }, txt("icone"), txt("iconePng"))

@Suppress("UNCHECKED_CAST")
fun DocumentSnapshot.paraLista() = Lista(id, txt("nome"), txt("dono"),
    (get("membros") as? List<String>) ?: emptyList(), (get("nomes") as? Map<String, String>) ?: emptyMap(),
    txt("codigo"), txt("situacao").ifBlank { Lista.SITUACAO_ABERTA }, getTimestamp("criadaEm"),
    getTimestamp("encerradaEm"), txt("encerradaPor"))

fun DocumentSnapshot.paraItem() = Item(id, txt("produtoId"), txt("nome"), txt("categoria").ifBlank { "Outros" },
    txt("unidade").ifBlank { "un" }, txt("icone"), num("quantidade").takeIf { it > 0 } ?: 1.0, num("valorUnit"),
    getBoolean("comprado") == true, txt("compradoPor"), getBoolean("avulso") == true, getTimestamp("criadoEm"))

/** "Papel higiênico" -> "papel_higienico" (mesma regra do PC e dos nomes das figuras). */
fun slug(txt: String?): String = java.text.Normalizer.normalize(txt ?: "", java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

/** Para ordenar sem os acentos atrapalharem ("Água" fica no A). */
fun chaveOrdem(txt: String) = slug(txt)
