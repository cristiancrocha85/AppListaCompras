package br.listacompras.app

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.math.roundToLong

/*
 * Campos com máscara: a pessoa digita só números e o app põe a vírgula sozinho.
 *   Valor:      1 2 5 0  ->  R$ 12,50
 *   Quantidade em kg ou L (2 casas):  1 5 0  ->  1,50
 *   Quantidade nas outras unidades: número inteiro.
 */

/** Unidades que aceitam quantidade quebrada (com vírgula). */
fun unidadeComVirgula(unidade: String) = unidade.equals("kg", true) || unidade.equals("L", true)

private const val MAX_DIGITOS = 9

private fun soDigitos(t: String) = t.filter { it.isDigit() }.trimStart('0').take(MAX_DIGITOS)

/** Centavos (ou centésimos) em texto com vírgula: 1250 -> "12,50". */
private fun comVirgula(centesimos: Long): String {
    val inteiro = centesimos / 100
    val resto = (centesimos % 100).toString().padStart(2, '0')
    val milhar = inteiro.toString().reversed().chunked(3).joinToString(".").reversed()
    return "$milhar,$resto"
}

private fun noFim(txt: String) = TextFieldValue(txt, TextRange(txt.length))

fun centesimos(v: Double): Long = (v * 100).roundToLong().coerceAtLeast(0)

/** Campo de valor em reais. [centavos] = 0 mostra vazio. */
@Composable
fun CampoValor(centavos: Long, aoMudar: (Long) -> Unit, rotulo: String = "Valor unitário",
               ajuda: String? = null, modifier: Modifier = Modifier) {
    val txt = if (centavos == 0L) "" else "R$ " + comVirgula(centavos)
    OutlinedTextField(noFim(txt), { novo -> aoMudar(soDigitos(novo.text).toLongOrNull() ?: 0L) },
        label = { Text(rotulo) }, singleLine = true, modifier = modifier,
        placeholder = { Text("R$ 0,00") },
        supportingText = if (ajuda != null) { { Text(ajuda) } } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}

/**
 * Quantidade guardada em centésimos (150 = 1,50). Em kg e L tem 2 casas automáticas;
 * nas outras unidades é inteiro (a pessoa digita 3 e fica 3).
 */
@Composable
fun CampoQuantidade(centesimos: Long, unidade: String, aoMudar: (Long) -> Unit, modifier: Modifier = Modifier) {
    val virgula = unidadeComVirgula(unidade)
    val txt = when {
        centesimos == 0L -> ""
        virgula -> comVirgula(centesimos)
        else -> (centesimos / 100).toString()
    }
    OutlinedTextField(noFim(txt), { novo ->
        val d = soDigitos(novo.text).toLongOrNull() ?: 0L
        aoMudar(if (virgula) d else d * 100)
    }, label = { Text("Quantidade ($unidade)") }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}
