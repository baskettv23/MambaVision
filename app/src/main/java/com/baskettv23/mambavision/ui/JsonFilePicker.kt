package com.baskettv23.mambavision.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Selector de archivos .json propio (Google TV no trae uno).
 * Busca en Descargas, Documentos y la memoria principal.
 */
@Composable
fun JsonFilePicker(close: () -> Unit, onPick: (File) -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }
    var files by remember { mutableStateOf<List<File>?>(null) }
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        files = withContext(Dispatchers.IO) {
            val roots = listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                Environment.getExternalStorageDirectory(),
            )
            roots.flatMap { r -> r.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.equals("json", true) }.toList() }
                .distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }.take(200)
        }
    }
    AlertDialog(onDismissRequest = close, containerColor = C.surface,
        title = { Text("Escoge el archivo .json", color = C.text) },
        text = {
            Column {
                when {
                    !granted -> Text("Dale permiso a MambaVision para ver tus archivos.", color = C.muted)
                    files == null -> Loading()
                    files!!.isEmpty() -> Text("No encontré archivos .json en Descargas ni Documentos.\n\nTambién puedes importarlo en el teléfono y pasarlo con Ajustes → Enviar a la TV.", color = C.muted, fontSize = 13.sp)
                    else -> LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(files!!) { f ->
                            Column(Modifier.fillMaxWidth().focusClick { onPick(f) }.padding(horizontal = 8.dp, vertical = 10.dp)) {
                                Text(f.name, color = C.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(f.parentFile?.name ?: "", color = C.muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Cerrar", color = C.gold) } })
}
