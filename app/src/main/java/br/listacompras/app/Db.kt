package br.listacompras.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.util.UUID

/*
 * Banco local do celular. Mesma estrutura e mesmas regras do PC (listacompras/db.py).
 * Cada alteração vira uma "op" que é aplicada aqui e depois enviada ao OneDrive.
 * Conflito: por campo, vence a alteração mais recente (ts, dev).
 */

data class Produto(val id: String, val nome: String, val categoria: String, val unidade: String,
                   val precoRef: Double, val icone: String)

data class Lista(val id: String, val nome: String, val situacao: String, val criadaPor: String,
                 val criadaEm: Long, val finalizadaPor: String?, val finalizadaEm: Long?) {
    val concluida get() = situacao == "concluida"
}

data class Item(val id: String, val listaId: String, val produtoId: String?, val nome: String,
                val unidade: String, val quantidade: Double, val valorUnit: Double,
                val comprado: Boolean, val compradoPor: String?, val nota: String,
                val categoria: String? = null) {
    val subtotal get() = quantidade * valorUnit
}

data class Membro(val id: String, val nome: String, val email: String, val permissao: String)

data class Totais(val n: Int, val qtd: Double, val total: Double, val comprado: Double)

data class Op(val tab: String, val id: String, val f: JSONObject, val ts: Long, val dev: String,
              val por: String) {
    fun json(): JSONObject = JSONObject().put("tab", tab).put("id", id).put("f", f)
        .put("ts", ts).put("dev", dev).put("por", por)

    companion object {
        fun de(o: JSONObject) = Op(o.getString("tab"), o.getString("id"), o.getJSONObject("f"),
            o.getLong("ts"), o.getString("dev"), o.optString("por", "?"))
    }
}

object Permissao {
    val ordem = listOf("ver", "marcar", "editar", "dono")
    val texto = mapOf("ver" to "Só ver", "marcar" to "Marcar itens",
        "editar" to "Criar e editar listas", "dono" to "Dono")
}

private val TABELAS = mapOf(
    "produtos" to setOf("nome", "categoria", "unidade", "preco_ref", "icone", "excluido"),
    "listas" to setOf("nome", "situacao", "criada_por", "criada_em", "finalizada_por",
        "finalizada_em", "origem_id", "excluido"),
    "itens" to setOf("lista_id", "produto_id", "nome", "unidade", "quantidade", "valor_unit",
        "comprado", "comprado_por", "nota", "excluido"),
    "membros" to setOf("nome", "email", "permissao", "excluido"),
)

private val ESQUEMA = listOf(
    """CREATE TABLE IF NOT EXISTS produtos(id TEXT PRIMARY KEY, nome TEXT, categoria TEXT,
       unidade TEXT, preco_ref REAL, icone TEXT, excluido INTEGER DEFAULT 0)""",
    """CREATE TABLE IF NOT EXISTS listas(id TEXT PRIMARY KEY, nome TEXT, situacao TEXT DEFAULT 'aberta',
       criada_por TEXT, criada_em INTEGER, finalizada_por TEXT, finalizada_em INTEGER,
       origem_id TEXT, excluido INTEGER DEFAULT 0)""",
    """CREATE TABLE IF NOT EXISTS itens(id TEXT PRIMARY KEY, lista_id TEXT, produto_id TEXT,
       nome TEXT, unidade TEXT, quantidade REAL DEFAULT 1, valor_unit REAL DEFAULT 0,
       comprado INTEGER DEFAULT 0, comprado_por TEXT, nota TEXT, excluido INTEGER DEFAULT 0)""",
    "CREATE INDEX IF NOT EXISTS ix_itens_lista ON itens(lista_id)",
    """CREATE TABLE IF NOT EXISTS membros(id TEXT PRIMARY KEY, nome TEXT, email TEXT,
       permissao TEXT, excluido INTEGER DEFAULT 0)""",
    """CREATE TABLE IF NOT EXISTS _versoes(tab TEXT, id TEXT, campo TEXT, ts INTEGER, dev TEXT,
       PRIMARY KEY(tab, id, campo))""",
    "CREATE TABLE IF NOT EXISTS _pendentes(seq INTEGER PRIMARY KEY AUTOINCREMENT, op TEXT)",
    "CREATE TABLE IF NOT EXISTS _aplicados(dev TEXT PRIMARY KEY, ultimo_seq INTEGER)",
    "CREATE TABLE IF NOT EXISTS _config(chave TEXT PRIMARY KEY, valor TEXT)",
)

class Db private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx.applicationContext, "lista.db", null, 1) {

    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) { inst ?: Db(ctx).also { inst = it } }
        fun novoId(): String = UUID.randomUUID().toString().replace("-", "")
    }

    override fun onCreate(db: SQLiteDatabase) { ESQUEMA.forEach { db.execSQL(it) } }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { ESQUEMA.forEach { db.execSQL(it) } }

    private val w get() = writableDatabase

    // ---------------- configuração local ----------------
    fun config(chave: String, padrao: String? = null): String? =
        w.rawQuery("SELECT valor FROM _config WHERE chave=?", arrayOf(chave)).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else padrao
        }

    fun setConfig(chave: String, valor: String?) {
        w.insertWithOnConflict("_config", null, ContentValues().apply {
            put("chave", chave); put("valor", valor)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    val devId: String
        @Synchronized get() = config("dev_id") ?: ("cel-" + novoId().take(12)).also { setConfig("dev_id", it) }
    val meuNome get() = (config("meu_nome") ?: "").ifBlank { "Celular" }
    val meuEmail get() = (config("meu_email", "") ?: "").trim().lowercase()

    // ---------------- operações ----------------
    /** Aplica uma op (local ou remota). Devolve os campos que mudaram. */
    @Synchronized
    fun aplicarOp(op: Op): Map<String, Any?> {
        val campos = TABELAS[op.tab] ?: return emptyMap()
        val mudou = mutableMapOf<String, Any?>()
        w.beginTransaction()
        try {
            val chaves = op.f.keys()
            while (chaves.hasNext()) {
                val campo = chaves.next()
                if (campo !in campos) continue
                val maisNovo = w.rawQuery(
                    "SELECT ts, dev FROM _versoes WHERE tab=? AND id=? AND campo=?",
                    arrayOf(op.tab, op.id, campo)
                ).use { c ->
                    if (!c.moveToFirst()) false else {
                        val ts = c.getLong(0); val dev = c.getString(1)
                        ts > op.ts || (ts == op.ts && dev >= op.dev)
                    }
                }
                if (maisNovo) continue
                w.execSQL("INSERT OR IGNORE INTO ${op.tab}(id) VALUES(?)", arrayOf(op.id))
                val valor = op.f.opt(campo)
                val cv = ContentValues()
                when (valor) {
                    null, JSONObject.NULL -> cv.putNull(campo)
                    is Boolean -> cv.put(campo, if (valor) 1 else 0)
                    is Int -> cv.put(campo, valor.toLong())
                    is Long -> cv.put(campo, valor)
                    is Number -> cv.put(campo, valor.toDouble())
                    else -> cv.put(campo, valor.toString())
                }
                w.update(op.tab, cv, "id=?", arrayOf(op.id))
                w.insertWithOnConflict("_versoes", null, ContentValues().apply {
                    put("tab", op.tab); put("id", op.id); put("campo", campo)
                    put("ts", op.ts); put("dev", op.dev)
                }, SQLiteDatabase.CONFLICT_REPLACE)
                mudou[campo] = if (valor == JSONObject.NULL) null else valor
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return mudou
    }

    /** Alteração feita neste celular: aplica e guarda para enviar. */
    fun gravar(tab: String, id: String, vararg campos: Pair<String, Any?>): String {
        val f = JSONObject()
        campos.forEach { (k, v) -> f.put(k, v ?: JSONObject.NULL) }
        val op = Op(tab, id, f, System.currentTimeMillis(), devId, meuNome)
        aplicarOp(op)
        w.insert("_pendentes", null, ContentValues().apply { put("op", op.json().toString()) })
        Sync.mudancaLocal()
        return id
    }

    fun pendentes(): List<Pair<Long, Op>> =
        w.rawQuery("SELECT seq, op FROM _pendentes ORDER BY seq", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to Op.de(JSONObject(c.getString(1)))) }
        }

    fun removerPendentes(ateSeq: Long) = w.delete("_pendentes", "seq<=?", arrayOf(ateSeq.toString()))

    fun ultimoAplicado(dev: String): Int =
        w.rawQuery("SELECT ultimo_seq FROM _aplicados WHERE dev=?", arrayOf(dev)).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    fun setUltimoAplicado(dev: String, seq: Int) {
        w.insertWithOnConflict("_aplicados", null, ContentValues().apply {
            put("dev", dev); put("ultimo_seq", seq)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------------- consultas ----------------
    private fun Cursor.s(c: String): String = getString(getColumnIndexOrThrow(c)) ?: ""
    private fun Cursor.sn(c: String): String? = getColumnIndexOrThrow(c).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.d(c: String): Double = getDouble(getColumnIndexOrThrow(c))
    private fun Cursor.l(c: String): Long = getLong(getColumnIndexOrThrow(c))
    private fun Cursor.ln(c: String): Long? = getColumnIndexOrThrow(c).let { if (isNull(it)) null else getLong(it) }

    fun produtos(busca: String = ""): List<Produto> =
        w.rawQuery("SELECT * FROM produtos WHERE COALESCE(excluido,0)=0 AND nome LIKE ? " +
                "ORDER BY nome COLLATE NOCASE", arrayOf("%$busca%")).use { c ->
            buildList {
                while (c.moveToNext()) add(Produto(c.s("id"), c.s("nome"), c.s("categoria"),
                    c.s("unidade"), c.d("preco_ref"), c.s("icone")))
            }
        }

    private fun lerLista(c: Cursor) = Lista(c.s("id"), c.s("nome"), c.s("situacao").ifEmpty { "aberta" },
        c.s("criada_por"), c.l("criada_em"), c.sn("finalizada_por"), c.ln("finalizada_em"))

    fun listas(): List<Lista> =
        w.rawQuery("SELECT * FROM listas WHERE COALESCE(excluido,0)=0 ORDER BY " +
                "CASE situacao WHEN 'concluida' THEN 1 ELSE 0 END, " +
                "COALESCE(finalizada_em, criada_em) DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(lerLista(c)) }
        }

    fun lista(id: String): Lista? =
        w.rawQuery("SELECT * FROM listas WHERE id=? AND COALESCE(excluido,0)=0", arrayOf(id)).use { c ->
            if (c.moveToFirst()) lerLista(c) else null
        }

    fun itens(listaId: String): List<Item> =
        w.rawQuery("SELECT i.*, p.categoria AS categoria FROM itens i " +
                "LEFT JOIN produtos p ON p.id = i.produto_id " +
                "WHERE i.lista_id=? AND COALESCE(i.excluido,0)=0 " +
                "ORDER BY i.comprado, i.nome COLLATE NOCASE", arrayOf(listaId)).use { c ->
            buildList {
                while (c.moveToNext()) add(Item(c.s("id"), c.s("lista_id"), c.sn("produto_id"),
                    c.s("nome"), c.s("unidade"), c.d("quantidade"), c.d("valor_unit"),
                    c.l("comprado") == 1L, c.sn("comprado_por"), c.s("nota"), c.sn("categoria")))
            }
        }

    fun totais(listaId: String): Totais =
        w.rawQuery("SELECT COUNT(*), COALESCE(SUM(quantidade),0), " +
                "COALESCE(SUM(quantidade*valor_unit),0), " +
                "COALESCE(SUM(CASE WHEN comprado=1 THEN quantidade*valor_unit END),0) " +
                "FROM itens WHERE lista_id=? AND COALESCE(excluido,0)=0", arrayOf(listaId)).use {
            it.moveToFirst(); Totais(it.getInt(0), it.getDouble(1), it.getDouble(2), it.getDouble(3))
        }

    fun membros(): List<Membro> =
        w.rawQuery("SELECT * FROM membros WHERE COALESCE(excluido,0)=0 ORDER BY " +
                "CASE permissao WHEN 'dono' THEN 0 ELSE 1 END, nome COLLATE NOCASE", null).use { c ->
            buildList {
                while (c.moveToNext()) add(Membro(c.s("id"), c.s("nome"), c.s("email"),
                    c.s("permissao").ifEmpty { "ver" }))
            }
        }

    fun minhaPermissao(): String {
        val ms = membros()
        if (ms.isEmpty()) return "dono"
        val eu = meuEmail
        return ms.firstOrNull { eu.isNotEmpty() && it.email.lowercase() == eu }?.permissao ?: "ver"
    }

    fun pode(acao: String) =
        Permissao.ordem.indexOf(minhaPermissao()) >= Permissao.ordem.indexOf(acao)

    // ---------------- ações ----------------
    fun salvarProduto(id: String?, nome: String, categoria: String, unidade: String, preco: Double): String =
        gravar("produtos", id ?: novoId(), "nome" to nome, "categoria" to categoria,
            "unidade" to unidade, "preco_ref" to preco,
            "icone" to nome.lowercase().replace(" ", "_"), "excluido" to 0)

    fun excluir(tab: String, id: String) = gravar(tab, id, "excluido" to 1)

    fun criarLista(nome: String, origem: String? = null): String =
        gravar("listas", novoId(), "nome" to nome, "situacao" to "aberta", "criada_por" to meuNome,
            "criada_em" to System.currentTimeMillis(), "origem_id" to origem, "excluido" to 0)

    fun adicionarItem(listaId: String, p: Produto, qtd: Double, valor: Double, nota: String = ""): String =
        gravar("itens", novoId(), "lista_id" to listaId, "produto_id" to p.id, "nome" to p.nome,
            "unidade" to p.unidade, "quantidade" to qtd, "valor_unit" to valor, "comprado" to 0,
            "comprado_por" to null, "nota" to nota, "excluido" to 0)

    fun marcar(item: Item, comprado: Boolean) =
        gravar("itens", item.id, "comprado" to (if (comprado) 1 else 0),
            "comprado_por" to (if (comprado) meuNome else null))

    fun finalizar(listaId: String) = gravar("listas", listaId, "situacao" to "concluida",
        "finalizada_por" to meuNome, "finalizada_em" to System.currentTimeMillis())

    fun reabrir(listaId: String) = gravar("listas", listaId, "situacao" to "aberta",
        "finalizada_por" to null, "finalizada_em" to null)

    fun novaListaComFaltantes(listaId: String): String {
        val orig = lista(listaId) ?: return listaId
        val nova = criarLista("${orig.nome} (o que faltou)", listaId)
        itens(listaId).filter { !it.comprado }.forEach {
            gravar("itens", novoId(), "lista_id" to nova, "produto_id" to it.produtoId,
                "nome" to it.nome, "unidade" to it.unidade, "quantidade" to it.quantidade,
                "valor_unit" to it.valorUnit, "comprado" to 0, "comprado_por" to null,
                "nota" to it.nota, "excluido" to 0)
        }
        return nova
    }

    fun salvarMembro(id: String?, nome: String, email: String, permissao: String): String =
        gravar("membros", id ?: novoId(), "nome" to nome, "email" to email.trim().lowercase(),
            "permissao" to permissao, "excluido" to 0)
}
