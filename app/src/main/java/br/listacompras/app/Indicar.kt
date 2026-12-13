package br.listacompras.app

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** QR Code de um texto (o link de download), em preto no fundo branco. */
fun qrCode(texto: String, tamanho: Int = 720): Bitmap {
    val m = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, tamanho, tamanho, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(tamanho * tamanho) { i -> if (m[i % tamanho, i / tamanho]) 0xFF1B1B1B.toInt() else -1 }
    return Bitmap.createBitmap(px, tamanho, tamanho, Bitmap.Config.ARGB_8888)
}

/** "Indicar o app": mostra o QR Code para a outra pessoa apontar a câmera, ou manda o link. */
@Composable
fun DialogoIndicar(fechar: () -> Unit) {
    val ctx = LocalContext.current
    val link = Config.DOWNLOAD
    val qr = remember(link) { qrCode(link).asImageBitmap() }
    val mensagem = "Estou usando o app Lista de Compras. Para instalar, toque no link (o download começa sozinho):\n$link"
    AlertDialog(onDismissRequest = fechar,
        title = { Text("Indicar o app") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("Peça para a outra pessoa apontar a câmera do celular para o código:",
                    textAlign = TextAlign.Center, fontSize = 15.sp)
                Image(qr, "QR Code para baixar o app",
                    Modifier.padding(vertical = 12.dp).size(240.dp).background(Color.White))
                Text("O download começa sozinho e a página mostra como instalar (Android).",
                    textAlign = TextAlign.Center, fontSize = 12.sp, color = Color.Gray)
            }
        },
        confirmButton = {
            Button(onClick = { compartilhar(ctx, mensagem, "com.whatsapp") }) { Text("Mandar o link") }
        },
        dismissButton = { TextButton(onClick = fechar) { Text("Fechar", fontWeight = FontWeight.Normal) } })
}
