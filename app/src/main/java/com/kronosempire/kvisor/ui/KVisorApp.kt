package com.kronosempire.kvisor.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.IOException

private data class GalleryImage(
    val uri: Uri,
    val name: String,
    val dateAdded: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KVisorApp() {
    val context = LocalContext.current
    var images by remember { mutableStateOf<List<GalleryImage>>(emptyList()) }
    var selectedImage by remember { mutableStateOf<GalleryImage?>(null) }
    var hasPermission by remember { mutableStateOf(hasImagePermission(context)) }
    var loading by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermission = hasImagePermission(context)
    }

    fun requestPermission() {
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(permissions)
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            loading = true
            images = loadImages(context)
            loading = false
        } else {
            images = emptyList()
        }
    }

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            "K-visor",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        IconButton(onClick = { /* Search UI will be added with gallery indexing. */ }) {
                            Icon(Icons.Outlined.Search, contentDescription = "Buscar")
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "Más opciones")
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Configuración") },
                                    onClick = { showMenu = false }
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Baúl privado") },
                                    onClick = { showMenu = false }
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
            when {
                !hasPermission -> PermissionState(
                    modifier = Modifier.padding(padding),
                    onRequest = ::requestPermission
                )
                loading -> Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
                images.isEmpty() -> EmptyGallery(Modifier.padding(padding))
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(images, key = { it.uri.toString() }) { image ->
                        AsyncImage(
                            model = image.uri,
                            contentDescription = image.name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(142.dp)
                                .clickable { selectedImage = image },
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                        )
                    }
                }
            }
        }
    }

    selectedImage?.let { image ->
        ImageViewer(
            image = image,
            onDismiss = { selectedImage = null }
        )
    }
}

@Composable
private fun PermissionState(modifier: Modifier = Modifier, onRequest: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Tu galería, en un solo lugar", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Permite el acceso a las imágenes para mostrar tu biblioteca.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(18.dp))
        TextButton(onClick = onRequest) { Text("Permitir acceso") }
    }
}

@Composable
private fun EmptyGallery(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            "Todavía no hay imágenes para mostrar.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ImageViewer(image: GalleryImage, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var recognizedText by remember(image.uri) { mutableStateOf<String?>(null) }
    var scanning by remember(image.uri) { mutableStateOf(true) }
    var showText by remember { mutableStateOf(false) }

    LaunchedEffect(image.uri) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val input = InputImage.fromFilePath(context, image.uri)
            recognizer.process(input)
                .addOnSuccessListener { result ->
                    recognizedText = result.text.takeIf { it.isNotBlank() }
                    scanning = false
                    recognizer.close()
                }
                .addOnFailureListener {
                    scanning = false
                    recognizer.close()
                }
        } catch (_: IOException) {
            scanning = false
            recognizer.close()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = image.uri,
                contentDescription = image.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (scanning) {
                    Surface(shape = CircleShape, color = Color(0x99000000)) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(12.dp).size(22.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    }
                } else if (!recognizedText.isNullOrBlank()) {
                    Surface(shape = RoundedCornerShape(24.dp), color = Color(0xCC202020)) {
                        IconButton(onClick = { showText = true }) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Extraer texto",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            ) {
                Text("Cerrar", color = Color.White)
            }
        }
    }

    if (showText && !recognizedText.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { showText = false },
            title = { Text("Texto reconocido") },
            text = { Text(recognizedText.orEmpty()) },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Texto de K-visor", recognizedText))
                    showText = false
                }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                    Text("Copiar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showText = false }) { Text("Cerrar") }
            }
        )
    }
}

private fun hasImagePermission(context: Context): Boolean {
    val permission = when {
        Build.VERSION.SDK_INT >= 34 -> {
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        }
        Build.VERSION.SDK_INT >= 33 ->
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        else ->
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    return permission
}

private fun loadImages(context: Context): List<GalleryImage> {
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.DATE_ADDED
    )
    val images = mutableListOf<GalleryImage>()
    context.contentResolver.query(
        collection,
        projection,
        null,
        null,
        "${MediaStore.Images.Media.DATE_ADDED} DESC"
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
        val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idColumn)
            images += GalleryImage(
                uri = ContentUris.withAppendedId(collection, id),
                name = cursor.getString(nameColumn).orEmpty(),
                dateAdded = cursor.getLong(dateColumn)
            )
        }
    }
    return images
}
