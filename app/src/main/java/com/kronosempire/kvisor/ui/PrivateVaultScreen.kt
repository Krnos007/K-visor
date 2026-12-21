package com.kronosempire.kvisor.ui

import android.content.Context
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.kronosempire.kvisor.vault.PrivateVaultStore
import com.kronosempire.kvisor.vault.VaultPinSecurity
import com.kronosempire.kvisor.vault.VaultOcrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PrivateVaultScreen(modifier: Modifier = Modifier, onClose: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = remember { PrivateVaultStore(context.applicationContext) }
    val vaultOcr = remember { VaultOcrEngine(context.applicationContext, store) }
    val pinSecurity = remember { VaultPinSecurity(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(context) {
        val window = (context as? FragmentActivity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    var unlocked by remember { mutableStateOf(false) }
    var needsPinSetup by remember { mutableStateOf(false) }
    var showPinEntry by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<PrivateVaultStore.Item>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<PrivateVaultStore.Item?>(null) }
    var pendingDelete by remember { mutableStateOf<PrivateVaultStore.Item?>(null) }
    var pickerInProgress by remember { mutableStateOf(false) }
    var vaultSearch by remember { mutableStateOf("") }
    var ocrText by remember { mutableStateOf<String?>(null) }
    var recognizedText by remember { mutableStateOf<String?>(null) }
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrJob by remember { mutableStateOf<Job?>(null) }
    var ocrMatches by remember { mutableStateOf<Set<String>>(emptySet()) }
    val filteredItems = remember(items, vaultSearch, ocrMatches) {
        if (vaultSearch.isBlank()) items else items.filter {
            it.displayName.contains(vaultSearch, ignoreCase = true) || it.id in ocrMatches
        }
    }

    LaunchedEffect(selected?.id) {
        ocrJob?.cancel()
        ocrJob = null
        ocrBusy = false
        ocrText = null
        recognizedText = null
    }

    LaunchedEffect(items, vaultSearch, unlocked) {
        ocrMatches = emptySet()
        if (unlocked && vaultSearch.isNotBlank()) {
            delay(300)
            val ids = items.map { it.id }
            try {
                ocrMatches = vaultOcr.search(vaultSearch, ids)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ocrMatches = emptySet()
            }
        }
    }

    fun lockVault() {
        ocrJob?.cancel()
        ocrJob = null
        ocrBusy = false
        unlocked = false
        items = emptyList()
        selected = null
        pendingDelete = null
        ocrText = null
        recognizedText = null
        ocrMatches = emptySet()
        vaultSearch = ""
        showPinEntry = false
        needsPinSetup = false
        pin = ""
        pinConfirm = ""
        pinError = ""
        error = null
    }

    fun refresh() {
        scope.launch {
            busy = true
            val result = withContext(Dispatchers.IO) { runCatching { store.list() } }
            result.onSuccess { items = it }.onFailure { error = it.message ?: "No se pudo leer el baúl." }
            busy = false
        }
    }

    fun authenticate() {
        if (!pinSecurity.hasPin()) {
            needsPinSetup = true
            return
        }
        val activity = context as? FragmentActivity
        val available = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        if (activity == null || !available) {
            showPinEntry = true
            return
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked = true
                refresh()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                showPinEntry = true
                pinError = errString.toString()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Baúl privado")
            .setSubtitle("Confirma tu identidad para abrir tus imágenes cifradas")
            .setNegativeButtonText("Usar PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(info)
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        pickerInProgress = false
        if (uri != null && unlocked) {
            scope.launch {
                busy = true
                error = null
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "Imagen"
                        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                        store.importImage(uri, name, mime)
                    }
                }
                result.onSuccess { refresh() }.onFailure { error = it.message ?: "No se pudo importar la imagen." }
                busy = false
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !pickerInProgress) {
                lockVault()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) { authenticate() }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Baúl privado", style = MaterialTheme.typography.headlineSmall)
                Text("Imágenes cifradas y almacenadas solo en este dispositivo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (unlocked) TextButton(onClick = ::lockVault) { Text("Bloquear") }
                TextButton(onClick = onClose) { Text("Cerrar") }
            }
        }
        if (!unlocked) {
            Card(
                modifier = Modifier.fillMaxWidth().border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(20.dp)),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Contenido protegido", style = MaterialTheme.typography.titleMedium)
                    Text("El baúl no muestra miniaturas ni nombres hasta autenticarte.", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = ::authenticate) { Text("Desbloquear baúl") }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(items.size.toString() + " elementos", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = {
                    pickerInProgress = true
                    importLauncher.launch("image/*")
                }, enabled = !busy) { Text("Importar imagen") }
            }
            OutlinedTextField(value = vaultSearch, onValueChange = { vaultSearch = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Buscar por nombre o texto reconocido") }, supportingText = { Text("El texto OCR debe haberse reconocido previamente en cada imagen.") })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (busy && items.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (filteredItems.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (items.isEmpty()) "El baúl está vacío. Importa una imagen para guardar una copia cifrada." else "No hay imágenes que coincidan con la búsqueda.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    items(filteredItems, key = { it.id }) { item ->
                        Card(
                            onClick = { selected = item },
                            modifier = Modifier.fillMaxWidth().border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(16.dp)),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.displayName, modifier = Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.bodyLarge)
                                if (item.id in ocrMatches) {
                                    Text("Coincidencia OCR", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { pendingDelete = item }) { Text("Eliminar") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (needsPinSetup) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Crear PIN del baúl") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Crea un PIN exclusivo del baúl. No cambiará el PIN de la papelera.")
                    OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(12) }, label = { Text("PIN") })
                    OutlinedTextField(value = pinConfirm, onValueChange = { pinConfirm = it.filter(Char::isDigit).take(12) }, label = { Text("Confirmar PIN") })
                    if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pin.length !in 6..12 || pin != pinConfirm) pinError = "Los PIN deben coincidir y tener entre 6 y 12 dígitos."
                    else {
                        pinSecurity.setPin(pin)
                        needsPinSetup = false
                        pin = ""; pinConfirm = ""; pinError = ""
                        unlocked = true
                        refresh()
                    }
                }) { Text("Crear y abrir") }
            },
            dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } }
        )
    }

    if (showPinEntry) {
        AlertDialog(
            onDismissRequest = { showPinEntry = false; pin = ""; pinError = "" },
            title = { Text("PIN del baúl") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(12) }, label = { Text("PIN") })
                    if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error)
                    val remaining = pinSecurity.lockoutRemainingMillis()
                    if (remaining > 0) Text("Espera " + ((remaining + 999) / 1000) + " s para volver a intentarlo.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pinSecurity.verifyPin(pin)) {
                        showPinEntry = false; pin = ""; pinError = ""
                        unlocked = true
                        refresh()
                    } else pinError = if (pinSecurity.lockoutRemainingMillis() > 0) "Demasiados intentos. Inténtalo más tarde." else "PIN incorrecto."
                }, enabled = pinSecurity.lockoutRemainingMillis() == 0L) { Text("Desbloquear") }
            },
            dismissButton = { TextButton(onClick = { showPinEntry = false; pin = ""; pinError = "" }) { Text("Cancelar") } }
        )
    }

    selected?.let { item ->
        val selectedIndex = filteredItems.indexOfFirst { it.id == item.id }
        val canNavigate = selectedIndex >= 0 && filteredItems.size > 1
        val stream = remember(item.id) { runCatching { store.openImage(item.id) }.getOrNull() }
        DisposableEffect(stream) {
            onDispose { runCatching { stream?.close() } }
        }
        val privateImageRequest = remember(item.id, stream) {
            stream?.let {
                ImageRequest.Builder(context)
                    .data(it)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
        }
        AlertDialog(
            onDismissRequest = { selected = null; ocrText = null; recognizedText = null },
            title = { Text(item.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canNavigate) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { selected = filteredItems[selectedIndex - 1] },
                                enabled = selectedIndex > 0
                            ) { Text("Anterior") }
                            Text(
                                "${selectedIndex + 1} de ${filteredItems.size}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            TextButton(
                                onClick = { selected = filteredItems[selectedIndex + 1] },
                                enabled = selectedIndex < filteredItems.lastIndex
                            ) { Text("Siguiente") }
                        }
                    }
                    if (privateImageRequest != null) AsyncImage(
                        model = privateImageRequest,
                        contentDescription = item.displayName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .pointerInput(item.id, selectedIndex, filteredItems.size) {
                                var horizontalDrag = 0f
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        horizontalDrag += dragAmount
                                    },
                                    onDragEnd = {
                                        val threshold = 72.dp.toPx()
                                        when {
                                            horizontalDrag <= -threshold && selectedIndex in 0 until filteredItems.lastIndex ->
                                                selected = filteredItems[selectedIndex + 1]
                                            horizontalDrag >= threshold && selectedIndex > 0 ->
                                                selected = filteredItems[selectedIndex - 1]
                                        }
                                        horizontalDrag = 0f
                                    },
                                    onDragCancel = { horizontalDrag = 0f }
                                )
                            },
                        contentScale = ContentScale.Fit
                    )
                    else Text("No se pudo abrir la imagen cifrada.", color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = {
                            ocrBusy = true; ocrText = null; recognizedText = null
                            ocrJob = scope.launch {
                                try {
                                    val text = withContext(Dispatchers.IO) { vaultOcr.recognize(item.id) }
                                    if (selected?.id == item.id && unlocked) {
                                        recognizedText = text
                                        ocrText = text ?: "No se encontró texto en esta imagen."
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (selected?.id == item.id && unlocked) {
                                        recognizedText = null
                                        ocrText = "No se pudo reconocer el texto: " + (failure.message ?: "error")
                                    }
                                } finally {
                                    ocrBusy = false
                                    ocrJob = null
                                }
                            }
                        }, enabled = !ocrBusy) { Text("Reconocer texto") }
                        if (ocrBusy) CircularProgressIndicator(modifier = Modifier.height(24.dp))
                    }
                    ocrText?.let { text ->
                        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
                    }
                    recognizedText?.let { text ->
                        TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("Copiar texto reconocido") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null; ocrText = null; recognizedText = null }) { Text("Cerrar") } }
        )
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Eliminar del baúl") },
            text = { Text("Se eliminará la copia cifrada de «" + item.displayName + "». El archivo original de la galería no se modificará.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { store.delete(item.id) } }
                        result.onSuccess { vaultOcr.delete(item.id); refresh() }.onFailure { error = it.message ?: "No se pudo eliminar." }
                    }
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancelar") } }
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
