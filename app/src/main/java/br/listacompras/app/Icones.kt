package br.listacompras.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Ícones que não vêm no pacote básico do Material (desenho 24x24 do Material Icons). */
object Icones {
    private fun icone(nome: String, d: String) = ImageVector.Builder(nome, 24.dp, 24.dp, 24f, 24f)
        .addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black)).build()

    val Mic = icone("mic", "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z")
    val Link = icone("link", "M3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1s-1.39 3.1-3.1 3.1h-4V17h4c2.76 0 5-2.24 5-5s-2.24-5-5-5z")
    val Pessoas = icone("pessoas", "M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5c-1.66 0-3 1.34-3 3s1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5C6.34 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z")
    val Qr = icone("qr", "M3 11h8V3H3v8zm2-6h4v4H5V5zM3 21h8v-8H3v8zm2-6h4v4H5v-4zM13 3v8h8V3h-8zm6 6h-4V5h4v4zM19 19h2v2h-2zM13 13h2v2h-2zM15 15h2v2h-2zM13 17h2v2h-2zM15 19h2v2h-2zM17 17h2v2h-2zM17 13h2v2h-2zM19 15h2v2h-2z")
    val Menos = icone("menos", "M19 13H5v-2h14v2z")
}

/** Cores da cara nova (o verde/laranja principal continua vindo do tema: oficial verde, teste laranja). */
object Cores {
    val Fundo = Color(0xFFF3F6F1)
    val Texto = Color(0xFF17231B)
    val Suave = Color(0xFF55645A)
    val Trilho = Color(0xFFE8EEE9)
    val Borda = Color(0xFFC9D6CD)
    val VerdeClaro = Color(0xFFE3F1E6)
    val Laranja = Color(0xFFC2560F)
    val LaranjaClaro = Color(0xFFFFF0E3)
    val Azul = Color(0xFF2F55B5)
    val AzulClaro = Color(0xFFE8EEFB)
    val Aviso = Color(0xFFFFF6DC)
    val AvisoTexto = Color(0xFF5B4700)
    val Carrinho = Color(0xFFEEF3EF)
}
