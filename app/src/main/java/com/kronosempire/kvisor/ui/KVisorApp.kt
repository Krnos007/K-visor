package com.kronosempire.kvisor.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items as columnItems
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.kronosempire.kvisor.ocr.OcrTextStore
import com.kronosempire.kvisor.ocr.TextRecognitionEngine
import com.kronosempire.kvisor.gallery.GalleryPhotoAnalyzer
import com.kronosempire.kvisor.trash.TrashStore
import com.kronosempire.kvisor.trash.TrashEntry
import com.kronosempire.kvisor.trash.TrashPinSecurity
import com.kronosempire.kvisor.trash.TrashCleanupWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class GalleryImage(
    val uri: Uri,
    val name: String,
    val albumName: String,
    val relativePath: String = "",
    val mimeType: String = "",
    val size: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val dateTaken: Long = 0L,
    val dateAdded: Long = 0L
)

private enum class GalleryLayout { GRID, PINTEREST }

private enum class GallerySort(val label: String) {
    NEWEST("Más recientes"),
    OLDEST("Más antiguas"),
    NAME_ASC("Nombre A–Z"),
    NAME_DESC("Nombre Z–A"),
    LARGEST("Mayor tamaño"),
    SMALLEST("Menor tamaño"),
    RESOLUTION_HIGH("Mayor resolución"),
    RESOLUTION_LOW("Menor resolución")
}

private fun GalleryImage.sortTimestamp(): Long =
    dateTaken.takeIf { it > 0L } ?: dateAdded * 1000L

private fun galleryImageComparator(sort: GallerySort): Comparator<GalleryImage> =
    Comparator { first, second ->
        when (sort) {
            GallerySort.NEWEST -> second.sortTimestamp().compareTo(first.sortTimestamp())
            GallerySort.OLDEST -> first.sortTimestamp().compareTo(second.sortTimestamp())
            GallerySort.NAME_ASC -> first.name.compareTo(second.name, ignoreCase = true)
            GallerySort.NAME_DESC -> second.name.compareTo(first.name, ignoreCase = true)
            GallerySort.LARGEST -> second.size.compareTo(first.size)
            GallerySort.SMALLEST -> first.size.compareTo(second.size)
            GallerySort.RESOLUTION_HIGH -> (second.width.toLong() * second.height).compareTo(first.width.toLong() * first.height)
            GallerySort.RESOLUTION_LOW -> (first.width.toLong() * first.height).compareTo(second.width.toLong() * second.height)
        }
    }

private enum class SmartCollection(val title: String) {
    ALL("Todas las imágenes"),
    FAVORITES("Favoritos"),
    SCREENSHOTS("Capturas de pantalla"),
    CAMERA("Fotos de cámara"),
    DUPLICATES("Duplicadas"),
    SIMILAR("Imágenes similares")
}

private fun GalleryImage.isScreenshot(): Boolean {
    val source = "${albumName} ${name} ${relativePath}".lowercase()
    return listOf("screenshot", "screen_shot", "screen shot", "captura de pantalla", "capturas").any(source::contains)
}

private fun GalleryImage.isCameraPhoto(): Boolean {
    if (isScreenshot()) return false
    val path = relativePath.lowercase().replace('\\', '/').trimStart('/')
    val source = "${albumName}/$path"
    return path.startsWith("dcim/") ||
        source.contains("/camera/") ||
        albumName.equals("camera", ignoreCase = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KVisorApp(
    incomingUris: List<Uri> = emptyList(),
    onIncomingUrisHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val ocrTextStore = remember { OcrTextStore(context.applicationContext) }
    val trashStore = remember { TrashStore.get(context.applicationContext) }
    val trashPin = remember { TrashPinSecurity(context.applicationContext) }
    val favoritesPrefs = remember { context.getSharedPreferences("kvisor_gallery", Context.MODE_PRIVATE) }
    var favoriteUris by remember {
        mutableStateOf(favoritesPrefs.getStringSet("favorites", emptySet()).orEmpty().toSet())
    }
    var showFavoritesOnly by remember { mutableStateOf(false) }
    var selectedSmartCollection by remember { mutableStateOf(SmartCollection.ALL) }
    var galleryLayout by remember { mutableStateOf(GalleryLayout.GRID) }
    val sortPrefs = remember { context.getSharedPreferences("kvisor_sort", Context.MODE_PRIVATE) }
    var sortOption by remember {
        mutableStateOf(
            runCatching {
                GallerySort.valueOf(sortPrefs.getString("option", GallerySort.NEWEST.name) ?: GallerySort.NEWEST.name)
            }.getOrDefault(GallerySort.NEWEST)
        )
    }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val appearancePrefs = remember { context.getSharedPreferences("kvisor_appearance", Context.MODE_PRIVATE) }
    var themeMode by remember {
        mutableStateOf(runCatching {
            KVisorThemeMode.valueOf(appearancePrefs.getString("theme_mode", KVisorThemeMode.SYSTEM.name) ?: KVisorThemeMode.SYSTEM.name)
        }.getOrDefault(KVisorThemeMode.SYSTEM))
    }
    var showAppearanceSettings by remember { mutableStateOf(false) }
    val boardPrefs = remember { context.getSharedPreferences("kvisor_board", Context.MODE_PRIVATE) }
    var boardUris by remember { mutableStateOf(boardPrefs.getStringSet("saved", emptySet()).orEmpty().toSet()) }
    var duplicateGroups by remember { mutableStateOf<List<Set<String>>>(emptyList()) }
    var similarGroups by remember { mutableStateOf<List<Set<String>>>(emptyList()) }
    var showGroupBrowser by remember { mutableStateOf(false) }
    var selectedReviewGroup by remember { mutableStateOf<Set<String>?>(null) }
    val reviewPrefs = remember { context.getSharedPreferences("kvisor_review", Context.MODE_PRIVATE) }
    var keepForReview by remember {
        mutableStateOf(reviewPrefs.getStringSet("keep", emptySet()).orEmpty().toSet())
    }
    var reviewGroupType by remember { mutableStateOf(SmartCollection.DUPLICATES) }
    fun markToKeep(uri: String) {
        val updated = keepForReview + uri
        keepForReview = updated
        reviewPrefs.edit().putStringSet("keep", updated.toSet()).apply()
    }
    val duplicateUris = remember(duplicateGroups) { duplicateGroups.flatten().toSet() }
    val similarUris = remember(similarGroups) { similarGroups.flatten().toSet() }
    var analysisRunning by remember { mutableStateOf(false) }
    var analysisProgress by remember { mutableStateOf(0) }
    var analysisTotal by remember { mutableStateOf(0) }
    var analysisJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scope = rememberCoroutineScope()
    var libraryImages by remember { mutableStateOf<List<GalleryImage>>(emptyList()) }
    var sharedImages by remember { mutableStateOf<List<GalleryImage>>(emptyList()) }
    val images = remember(libraryImages, sharedImages) {
        (sharedImages + libraryImages).distinctBy { it.uri }
    }
    var selectedImageIndex by remember { mutableStateOf<Int?>(null) }
    var hasPermission by remember { mutableStateOf(hasImagePermission(context)) }
    var loading by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showAlbums by remember { mutableStateOf(false) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var trashEntries by remember { mutableStateOf<List<TrashEntry>>(emptyList()) }
    var trashedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showTrash by remember { mutableStateOf(false) }
    var showPrivateVault by remember { mutableStateOf(false) }
    var showPinSetup by remember { mutableStateOf(false) }
    var showPinEntry by remember { mutableStateOf(false) }
    var showTrashConfirm by remember { mutableStateOf(false) }
    var pinDraft by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf("") }
    var trashMessage by remember { mutableStateOf("") }
    var pendingDeleteUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    fun refreshTrash() {
        scope.launch {
            val entries = withContext(Dispatchers.IO) { trashStore.purgeExpired(); trashStore.list() }
            trashEntries = entries
            trashedUris = entries.map { it.originalUri }.toSet()
        }
    }

    fun unlockTrash() {
        if (!trashPin.hasPin()) {
            pinDraft = ""; pinConfirm = ""; pinError = ""; showPinSetup = true
            return
        }
        val activity = context as? FragmentActivity
        val available = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        if (activity == null || !available) { showPinEntry = true; return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { showTrash = true; refreshTrash() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { showPinEntry = true }
        })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle("Papelera protegida")
            .setSubtitle("Confirma tu identidad para continuar").setNegativeButtonText("Usar PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build()
        prompt.authenticate(info)
    }

    fun toggleBoard(uri: Uri) {
        val key = uri.toString()
        val updated = if (key in boardUris) boardUris - key else boardUris + key
        boardUris = updated
        boardPrefs.edit().putStringSet("saved", updated.toSet()).apply()
    }

    fun toggleFavorite(uri: Uri) {
        val key = uri.toString()
        val updated = if (key in favoriteUris) favoriteUris - key else favoriteUris + key
        favoriteUris = updated
        favoritesPrefs.edit().putStringSet("favorites", updated.toSet()).apply()
    }
    var searchQuery by remember { mutableStateOf("") }
    var ocrMatchedUris by remember { mutableStateOf<Set<String>>(emptySet()) }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pending = pendingDeleteUris
        pendingDeleteUris = emptyList()
        if (result.resultCode == Activity.RESULT_OK) {
            scope.launch {
                withContext(Dispatchers.IO) { pending.forEach(trashStore::markSourceDeleted) }
                trashMessage = "Originales eliminados y archivados en la papelera"
                refreshTrash()
                libraryImages = withContext(Dispatchers.IO) { loadImages(context) }
            }
        } else if (pending.isNotEmpty()) {
            trashMessage = "No se autorizó la eliminación del original. La copia cifrada permanece en la papelera y el original sigue en la galería."
            refreshTrash()
        }
    }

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
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(permissions)
    }

    LaunchedEffect(Unit) {
        refreshTrash()
        val cleanup = PeriodicWorkRequestBuilder<TrashCleanupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "kvisor-trash-expiry-cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            cleanup
        )
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            loading = true
            val loadedImages = withContext(Dispatchers.IO) { loadImages(context) }
            libraryImages = loadedImages
            loading = false
        } else {
            libraryImages = emptyList()
        }
    }

    LaunchedEffect(incomingUris) {
        if (incomingUris.isNotEmpty()) {
            val newImages = incomingUris.map { uri ->
                GalleryImage(uri, uri.lastPathSegment?.substringAfterLast('/') ?: "Imagen compartida", "Compartidas")
            }
            sharedImages = (newImages + sharedImages).distinctBy { it.uri }
            selectedImageIndex = 0
            onIncomingUrisHandled()
        }
    }

    LaunchedEffect(searchQuery, images) {
        if (searchQuery.isBlank()) {
            ocrMatchedUris = emptySet()
        } else {
            delay(250)
            val query = searchQuery.trim()
            val matches = withContext(Dispatchers.IO) {
                runCatching { ocrTextStore.searchUris(query) }.getOrDefault(emptySet())
            }
            ocrMatchedUris = matches
        }
    }

    val albumNames = remember(images) { images.map { it.albumName }.distinct().sorted() }
    val visibleImages = remember(
        images, searchQuery, ocrMatchedUris, selectedAlbum, showFavoritesOnly, trashedUris,
        favoriteUris, selectedSmartCollection, duplicateUris, similarUris, galleryLayout, boardUris
    ) {
        images.filter { image ->
            val uri = image.uri.toString()
            val collectionMatch = when (selectedSmartCollection) {
                SmartCollection.ALL -> true
                SmartCollection.FAVORITES -> uri in favoriteUris
                SmartCollection.SCREENSHOTS -> image.isScreenshot()
                SmartCollection.CAMERA -> image.isCameraPhoto()
                SmartCollection.DUPLICATES -> uri in duplicateUris
                SmartCollection.SIMILAR -> uri in similarUris
            }
            collectionMatch && uri !in trashedUris &&
                (galleryLayout != GalleryLayout.PINTEREST || uri in boardUris) &&
                (!showFavoritesOnly || uri in favoriteUris) &&
                (selectedAlbum == null || image.albumName == selectedAlbum) &&
                (searchQuery.isBlank() ||
                    image.name.contains(searchQuery.trim(), ignoreCase = true) ||
                    uri in ocrMatchedUris)
        }
    }

    val sortedVisibleImages = remember(visibleImages, sortOption) {
        visibleImages.sortedWith(galleryImageComparator(sortOption))
    }
    val collectionCounts = remember(images, favoriteUris, trashedUris, duplicateUris, similarUris) {
        val available = images.filter { it.uri.toString() !in trashedUris }
        val availableUris = available.mapTo(mutableSetOf()) { it.uri.toString() }
        mapOf(
            SmartCollection.ALL to available.size,
            SmartCollection.FAVORITES to available.count { it.uri.toString() in favoriteUris },
            SmartCollection.SCREENSHOTS to available.count { it.isScreenshot() },
            SmartCollection.CAMERA to available.count { it.isCameraPhoto() },
            SmartCollection.DUPLICATES to duplicateUris.count { it in availableUris },
            SmartCollection.SIMILAR to similarUris.count { it in availableUris }
        )
    }

    KVisorTheme(mode = themeMode) {
        Scaffold(
            topBar = {
                Column {
                TopAppBar(
                    title = {
                        Text(
                            if (showPrivateVault) "Baúl privado" else if (selectedUris.isNotEmpty()) "${selectedUris.size} seleccionadas" else if (galleryLayout == GalleryLayout.PINTEREST) "Mi tablero" else "K-visor",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    navigationIcon = {
                        if (selectedUris.isNotEmpty()) {
                            IconButton(onClick = { selectedUris = emptySet() }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancelar selección")
                            }
                        }
                    },
                    actions = {
                        if (selectedUris.isNotEmpty()) {
                            IconButton(onClick = { showTrashConfirm = true }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Mover selección a papelera")
                            }
                            IconButton(onClick = {
                                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "image/*"
                                    putParcelableArrayListExtra(
                                        Intent.EXTRA_STREAM,
                                        ArrayList(selectedUris.toList())
                                    )
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Compartir imágenes"))
                            }) {
                                Icon(Icons.Outlined.Share, contentDescription = "Compartir selección")
                            }
                        } else {
                            TextButton(onClick = { showPrivateVault = true }) { Text("Baúl") }
                            IconButton(onClick = { showSearch = true }) {
                                Icon(Icons.Outlined.Search, contentDescription = "Buscar imágenes")
                            }
                            Box {
                                TextButton(onClick = { showMoreMenu = true }) { Text("Más") }
                                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Papelera protegida") },
                                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                        onClick = { showMoreMenu = false; unlockTrash() }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (galleryLayout == GalleryLayout.GRID) "Abrir tablero visual" else "Volver a galería") },
                                        leadingIcon = { Icon(Icons.Outlined.ViewQuilt, contentDescription = null) },
                                        onClick = {
                                            galleryLayout = if (galleryLayout == GalleryLayout.GRID) GalleryLayout.PINTEREST else GalleryLayout.GRID
                                            selectedSmartCollection = SmartCollection.ALL
                                            selectedAlbum = null
                                            showFavoritesOnly = false
                                            showMoreMenu = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Ordenar · ${sortOption.label}") },
                                        onClick = { showMoreMenu = false; showSortMenu = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Álbumes y colecciones") },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                                        onClick = { showMoreMenu = false; showAlbums = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Apariencia") },
                                        leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                                        onClick = { showMoreMenu = false; showAppearanceSettings = true }
                                    )
                                }
                                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                    GallerySort.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.label) },
                                            onClick = {
                                                sortOption = option
                                                sortPrefs.edit().putString("option", option.name).apply()
                                                showSortMenu = false
                                            },
                                            leadingIcon = if (sortOption == option) {
                                                { Text("✓", color = MaterialTheme.colorScheme.primary) }
                                            } else null
                                        )
                                    }
                                }
                            }
                        }
                    }
                )
                if (!showPrivateVault && selectedUris.isEmpty() && hasPermission) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmartCollection.entries.forEach { collection ->
                            val count = collectionCounts[collection] ?: 0
                            FilterChip(
                                selected = selectedSmartCollection == collection && selectedAlbum == null && !showFavoritesOnly,
                                onClick = {
                                    selectedSmartCollection = collection
                                    selectedAlbum = null
                                    showFavoritesOnly = false
                                },
                                label = { Text("${collection.title} · $count") }
                            )
                        }
                    }
                }
                }
            }
        ) { padding ->
            if (showPrivateVault) {
                PrivateVaultScreen(
                    modifier = Modifier.padding(padding),
                    onClose = { showPrivateVault = false }
                )
            } else when {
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
                visibleImages.isEmpty() -> EmptyGallery(
                    modifier = Modifier.padding(padding),
                    isSearchResult = searchQuery.isNotBlank()
                )
                else -> {
                    if (galleryLayout == GalleryLayout.PINTEREST) {
                        androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid(
                            columns = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize().padding(padding),
                            contentPadding = PaddingValues(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalItemSpacing = 8.dp
                        ) {
                            item(span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) {
                                Text(
                                    "Tablero visual · Guarda aquí tus imágenes favoritas e ideas",
                                    modifier = Modifier.padding(8.dp),
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            staggeredItems(sortedVisibleImages, key = { it.uri.toString() }) { image ->
                                GalleryTile(
                                    image = image,
                                    selected = image.uri in selectedUris,
                                    onClick = {
                                        if (selectedUris.isNotEmpty()) selectedUris = if (image.uri in selectedUris) selectedUris - image.uri else selectedUris + image.uri
                                        else selectedImageIndex = images.indexOf(image)
                                    },
                                    onLongClick = { selectedUris = selectedUris + image.uri },
                                    isPinned = true,
                                    onTogglePin = { toggleBoard(image.uri) },
                                    tall = image.height > image.width
                                )
                            }
                        }
                    } else {
                        val timelineGridState = rememberLazyGridState()
                        var showDateIndicator by remember { mutableStateOf(false) }
                        val firstVisibleIndex = timelineGridState.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0
                        val activeTimelineImage = sortedVisibleImages.getOrNull(firstVisibleIndex)
                        val timelineGroups = remember(sortedVisibleImages) {
                            sortedVisibleImages.groupBy { image ->
                                val timestamp = image.sortTimestamp()
                                if (timestamp > 0L) Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate().toString() else "Sin fecha"
                            }
                        }

                        LaunchedEffect(timelineGridState.isScrollInProgress, firstVisibleIndex) {
                            if (timelineGridState.isScrollInProgress) {
                                showDateIndicator = true
                                delay(950)
                                if (!timelineGridState.isScrollInProgress) showDateIndicator = false
                            } else {
                                showDateIndicator = false
                            }
                        }

                        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 112.dp),
                                state = timelineGridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(sortedVisibleImages, key = { it.uri.toString() }) { image ->
                                    GalleryTile(
                                        image = image,
                                        selected = image.uri in selectedUris,
                                        onClick = {
                                            if (selectedUris.isNotEmpty()) selectedUris = if (image.uri in selectedUris) selectedUris - image.uri else selectedUris + image.uri
                                            else selectedImageIndex = images.indexOf(image)
                                        },
                                        onLongClick = { selectedUris = selectedUris + image.uri },
                                        isPinned = image.uri.toString() in boardUris,
                                        onTogglePin = { toggleBoard(image.uri) }
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = showDateIndicator && activeTimelineImage != null,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                            ) {
                                val timestamp = activeTimelineImage?.sortTimestamp() ?: 0L
                                val date = if (timestamp > 0L) Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate() else null
                                val dayKey = date?.toString() ?: "Sin fecha"
                                val dayImages = timelineGroups[dayKey].orEmpty()
                                val cameraCount = dayImages.count { it.isCameraPhoto() }
                                val screenshotCount = dayImages.count { it.isScreenshot() }
                                val otherCount = dayImages.size - cameraCount - screenshotCount
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                    tonalElevation = 6.dp,
                                    shadowElevation = 4.dp
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                        Text(
                                            date?.year?.toString() ?: "Fecha no disponible",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            date?.format(DateTimeFormatter.ofPattern("MMMM", Locale("es")))?.replaceFirstChar { it.uppercase() } ?: "Sin fecha",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            date?.format(DateTimeFormatter.ofPattern("EEEE, d", Locale("es")))?.replaceFirstChar { it.uppercase() } ?: "Fecha no disponible",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            "${dayImages.size} fotos · Cámara ${cameraCount} · Capturas ${screenshotCount} · Otras ${otherCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAppearanceSettings) {
        AlertDialog(
            onDismissRequest = { showAppearanceSettings = false },
            title = { Text("Apariencia") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Elige cómo quieres ver K-visor. El cambio se aplica inmediatamente y queda guardado.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    KVisorThemeMode.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    themeMode = option
                                    appearancePrefs.edit().putString("theme_mode", option.name).apply()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = themeMode == option,
                                onClick = {
                                    themeMode = option
                                    appearancePrefs.edit().putString("theme_mode", option.name).apply()
                                }
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppearanceSettings = false }) { Text("Listo") }
            }
        )
    }

    if (showAlbums) {
        AlertDialog(
            onDismissRequest = { showAlbums = false },
            title = { Text("Colecciones inteligentes") },
            text = {
                Column {
                    Text(
                        "Clasificación local. Las fotos originales no se mueven ni se modifican.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        enabled = images.isNotEmpty(),
                        onClick = {
                            if (analysisRunning) {
                                analysisJob?.cancel()
                            } else {
                                analysisRunning = true
                                analysisProgress = 0
                                analysisTotal = images.size
                                analysisJob = scope.launch {
                                    try {
                                        val result = withContext(Dispatchers.IO) {
                                            GalleryPhotoAnalyzer.analyze(context, images.map { it.uri }) { done, total ->
                                                analysisProgress = done
                                                analysisTotal = total
                                            }
                                        }
                                        duplicateGroups = result.duplicateGroups
                                        similarGroups = result.similarGroups
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } finally {
                                        analysisRunning = false
                                        analysisJob = null
                                    }
                                }
                            }
                        }
                    ) {
                        Text(
                            if (analysisRunning) "Cancelar análisis · $analysisProgress / $analysisTotal"
                            else "Analizar duplicadas y similares"
                        )
                    }
                    if (analysisRunning) {
                        CircularProgressIndicator()
                    } else if (duplicateUris.isNotEmpty() || similarUris.isNotEmpty()) {
                        Text(
                            "${duplicateGroups.size} grupos duplicados · ${similarGroups.size} grupos similares",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.height(300.dp)) {
                        item { Text("Colecciones inteligentes", style = MaterialTheme.typography.titleSmall) }
                        columnItems(SmartCollection.values().toList(), key = { it.name }) { collection ->
                            val count = when (collection) {
                                SmartCollection.ALL -> images.size
                                SmartCollection.FAVORITES -> images.count { it.uri.toString() in favoriteUris }
                                SmartCollection.SCREENSHOTS -> images.count { it.isScreenshot() }
                                SmartCollection.CAMERA -> images.count { it.isCameraPhoto() }
                                SmartCollection.DUPLICATES -> duplicateUris.size
                                SmartCollection.SIMILAR -> similarUris.size
                            }
                            TextButton(onClick = {
                                selectedSmartCollection = collection
                                selectedAlbum = null
                                showFavoritesOnly = false
                                showAlbums = false
                                if (collection == SmartCollection.DUPLICATES || collection == SmartCollection.SIMILAR) {
                                    reviewGroupType = collection
                                    showGroupBrowser = true
                                }
                            }) {
                                Text(
                                    when (collection) {
                                        SmartCollection.DUPLICATES -> "${collection.title} · ${duplicateGroups.size} grupos"
                                        SmartCollection.SIMILAR -> "${collection.title} · ${similarGroups.size} grupos"
                                        else -> "${collection.title} · $count"
                                    }
                                )
                            }
                        }
                        item { Text("Álbumes", style = MaterialTheme.typography.titleSmall) }
                        columnItems(albumNames, key = { "album:$it" }) { album ->
                            val count = images.count { it.albumName == album }
                            TextButton(onClick = {
                                selectedAlbum = album
                                selectedSmartCollection = SmartCollection.ALL
                                showFavoritesOnly = false
                                showAlbums = false
                            }) { Text("$album · $count") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAlbums = false }) { Text("Cerrar") } }
        )
    }


    if (showGroupBrowser) {
        val groups = if (reviewGroupType == SmartCollection.DUPLICATES) duplicateGroups else similarGroups
        AlertDialog(
            onDismissRequest = { showGroupBrowser = false },
            title = { Text(if (reviewGroupType == SmartCollection.DUPLICATES) "Grupos duplicados · ${groups.size}" else "Grupos similares · ${groups.size}") },
            text = {
                Column {
                    Text(
                        "Abre un grupo para comparar sus imágenes. K-visor no elimina ni reemplaza archivos automáticamente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.height(360.dp)) {
                        columnItems((0 until groups.size).toList()) { index ->
                            val group = groups[index]
                            val members = images.filter { it.uri.toString() in group }
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { selectedReviewGroup = group },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                members.take(3).forEach { member ->
                                    AsyncImage(
                                        model = member.uri,
                                        contentDescription = member.name,
                                        modifier = Modifier.padding(4.dp).size(58.dp),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                    )
                                }
                                Column(Modifier.weight(1f).padding(8.dp)) {
                                    Text("Grupo ${index + 1} · ${members.size} imágenes")
                                    Text(
                                        members.firstOrNull()?.name ?: "Imágenes no disponibles",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                TextButton(onClick = { selectedReviewGroup = group }) { Text("Comparar") }
                            }
                        }
                        if (groups.isEmpty()) item {
                            Text("Aún no hay grupos. Ejecuta primero el análisis de duplicadas y similares.")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGroupBrowser = false }) { Text("Cerrar") }
            }
        )
    }

    selectedReviewGroup?.let { group ->
        val members = images.filter { it.uri.toString() in group }
        AlertDialog(
            onDismissRequest = { selectedReviewGroup = null },
            title = { Text("Comparar imágenes · ${members.size}") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.height(420.dp)) {
                    columnItems(members, key = { it.uri.toString() }) { member ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            AsyncImage(
                                model = member.uri,
                                contentDescription = member.name,
                                modifier = Modifier.fillMaxWidth().height(190.dp),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit
                            )
                            Text(member.name, style = MaterialTheme.typography.bodyMedium)
                            val timestamp = member.dateTaken.takeIf { it > 0L } ?: member.dateAdded * 1000L
                            Text(
                                if (timestamp > 0L) Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
                                    .format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", Locale("es")))
                                else "Fecha no disponible",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (member.size > 0L) Text(
                                "${"%.1f".format(member.size / 1_048_576f)} MB · ${member.width} × ${member.height}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(
                                enabled = member.uri.toString() !in keepForReview,
                                onClick = { markToKeep(member.uri.toString()) }
                            ) {
                                Text(if (member.uri.toString() in keepForReview) "Marcada para conservar" else "Marcar para conservar")
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedReviewGroup = null }) { Text("Listo") } }
        )
    }

    if (showPinSetup) {
        AlertDialog(
            onDismissRequest = { showPinSetup = false },
            title = { Text("Configurar PIN de la papelera") },
            text = {
                Column {
                    Text("Crea un PIN de 6 a 12 dígitos. También podrás usar tu huella cuando esté disponible.")
                    OutlinedTextField(value = pinDraft, onValueChange = { pinDraft = it.filter(Char::isDigit).take(12) }, label = { Text("Nuevo PIN") }, singleLine = true)
                    OutlinedTextField(value = pinConfirm, onValueChange = { pinConfirm = it.filter(Char::isDigit).take(12) }, label = { Text("Repetir PIN") }, singleLine = true)
                    if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pinDraft.length < 6) pinError = "El PIN debe tener al menos 6 dígitos"
                    else if (pinDraft != pinConfirm) pinError = "Los PIN no coinciden"
                    else {
                        trashPin.setPin(pinDraft); pinDraft = ""; pinConfirm = ""
                        showPinSetup = false; showTrash = true; refreshTrash()
                    }
                }) { Text("Guardar PIN") }
            },
            dismissButton = { TextButton(onClick = { showPinSetup = false }) { Text("Cancelar") } }
        )
    }

    if (showPinEntry) {
        AlertDialog(
            onDismissRequest = { showPinEntry = false; pinDraft = "" },
            title = { Text("Desbloquear papelera") },
            text = {
                Column {
                    OutlinedTextField(value = pinDraft, onValueChange = { pinDraft = it.filter(Char::isDigit).take(12) }, label = { Text("PIN") }, singleLine = true)
                    if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (trashPin.verifyPin(pinDraft)) {
                        pinDraft = ""; pinError = ""; showPinEntry = false; showTrash = true; refreshTrash()
                    } else {
                        val waitSeconds = (trashPin.lockoutRemainingMillis() + 999L) / 1000L
                        pinError = if (waitSeconds > 0L) "Bloqueado temporalmente. Intenta en $waitSeconds s" else "PIN incorrecto"
                    }
                }) { Text("Desbloquear") }
            },
            dismissButton = {
                TextButton(onClick = { pinDraft = ""; pinError = ""; showPinEntry = false; unlockTrash() }) { Text("Probar huella") }
            }
        )
    }

    if (showTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showTrashConfirm = false },
            title = { Text("Mover a la papelera") },
            text = { Text("Se guardará una copia cifrada durante 30 días. Podrás restaurarla antes de que venza el plazo. Android puede pedir autorización para eliminar también el original.") },
            confirmButton = {
                TextButton(onClick = {
                    showTrashConfirm = false
                    val selected = images.filter { it.uri in selectedUris }
                    scope.launch {
                        var moved = 0; var failed = 0
                        val needsApproval = mutableListOf<Uri>()
                        selected.forEach { image ->
                            val result = runCatching {
                                withContext(Dispatchers.IO) {
                                    trashStore.archiveAndDelete(image.uri, image.name, image.mimeType, image.relativePath, image.dateTaken)
                                }
                            }.getOrNull()
                            if (result != null) {
                                moved++
                                if (!result.originalDeleted) needsApproval += image.uri
                            } else failed++
                        }
                        selectedUris = emptySet()
                        refreshTrash()
                        libraryImages = withContext(Dispatchers.IO) { loadImages(context) }
                        trashMessage = "$moved guardadas · $failed errores"
                        if (needsApproval.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            pendingDeleteUris = needsApproval
                            runCatching {
                                val request = MediaStore.createDeleteRequest(context.contentResolver, needsApproval)
                                deleteRequestLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                            }.onFailure { trashMessage = "La copia está protegida, pero Android no permitió solicitar el borrado: ${it.message}" }
                        } else if (needsApproval.isNotEmpty()) {
                            trashMessage += " · Android no concedió permiso para borrar ${needsApproval.size} originales; siguen visibles en la galería."
                        }
                    }
                }) { Text("Mover a papelera") }
            },
            dismissButton = { TextButton(onClick = { showTrashConfirm = false }) { Text("Cancelar") } }
        )
    }

    if (showTrash) {
        val now = System.currentTimeMillis()
        val groups = trashEntries.groupBy { entry ->
            val days = ((entry.expiresAt - now).coerceAtLeast(0L) + 86_399_999L) / 86_400_000L
            when { days <= 1L -> "Vence en menos de 24 horas"; days <= 7L -> "Quedan 2–7 días"; else -> "Quedan 8–30 días" }
        }
        AlertDialog(
            onDismissRequest = { showTrash = false },
            title = { Text("Papelera · ${trashEntries.size}") },
            text = {
                Column {
                    Text("La copia cifrada se elimina definitivamente al cumplir 30 días. Si Android no autorizó borrar el original, este seguirá en el dispositivo.", style = MaterialTheme.typography.bodySmall)
                    if (trashMessage.isNotBlank()) Text(trashMessage, color = MaterialTheme.colorScheme.primary)
                    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.height(360.dp)) {
                        listOf("Vence en menos de 24 horas", "Quedan 2–7 días", "Quedan 8–30 días").forEach { heading ->
                            val entries = groups[heading].orEmpty()
                            if (entries.isNotEmpty()) {
                                item { Text("$heading · ${entries.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp)) }
                                columnItems(entries, key = { it.id }) { entry ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                                        Text(entry.displayName, style = MaterialTheme.typography.bodyMedium)
                                        val hours = (entry.remainingMillis / 3_600_000L).coerceAtLeast(0L)
                                        Text("Quedan ${hours / 24} días y ${hours % 24} horas · vence ${java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(java.util.Date(entry.expiresAt))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (!entry.sourceDeleted) {
                                            Text("El original aún existe en el dispositivo; la copia de seguridad está protegida", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                            TextButton(onClick = {
                                                val original = Uri.parse(entry.originalUri)
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                    runCatching {
                                                        pendingDeleteUris = listOf(original)
                                                        val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(original))
                                                        deleteRequestLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                                                    }.onFailure { trashMessage = "No se pudo solicitar el borrado: ${it.message}" }
                                                } else {
                                                    scope.launch {
                                                        var recoverySender: android.content.IntentSender? = null
                                                        val deleted = withContext(Dispatchers.IO) {
                                                            try {
                                                                context.contentResolver.delete(original, null, null) > 0
                                                            } catch (recoverable: RecoverableSecurityException) {
                                                                recoverySender = recoverable.userAction.actionIntent.intentSender
                                                                false
                                                            } catch (_: Exception) { false }
                                                        }
                                                        if (recoverySender != null) {
                                                            pendingDeleteUris = listOf(original)
                                                            deleteRequestLauncher.launch(IntentSenderRequest.Builder(recoverySender!!).build())
                                                        } else {
                                                            if (deleted) withContext(Dispatchers.IO) { trashStore.markSourceDeleted(original) }
                                                            trashMessage = if (deleted) "Original eliminado" else "Android no autorizó eliminar el original en esta versión"
                                                            refreshTrash()
                                                            libraryImages = withContext(Dispatchers.IO) { loadImages(context) }
                                                        }
                                                    }
                                                }
                                            }) { Text("Solicitar eliminación del original") }
                                        }
                                        Row {
                                            TextButton(onClick = {
                                                scope.launch {
                                                    val restored = runCatching { withContext(Dispatchers.IO) { trashStore.restore(entry.id) } }
                                                    trashMessage = if (restored.isSuccess) "Imagen restaurada" else restored.exceptionOrNull()?.message ?: "No se pudo restaurar"
                                                    refreshTrash()
                                                    libraryImages = withContext(Dispatchers.IO) { loadImages(context) }
                                                }
                                            }) { Text("Restaurar") }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) { trashStore.deletePermanently(entry.id) }
                                                    refreshTrash()
                                                }
                                            }) { Text("Eliminar copia") }
                                        }
                                    }
                                }
                            }
                        }
                        if (trashEntries.isEmpty()) item { Text("La papelera está vacía.", modifier = Modifier.padding(16.dp)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTrash = false }) { Text("Cerrar") } }
        )
    }

    if (showSearch) {
        AlertDialog(
            onDismissRequest = { showSearch = false },
            title = { Text("Buscar en la galería") },
            text = {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text("Nombre o texto reconocido") }
                )
            },
            confirmButton = {
                TextButton(onClick = { showSearch = false }) { Text("Listo") }
            },
            dismissButton = {
                TextButton(onClick = {
                    searchQuery = ""
                    showSearch = false
                }) { Text("Limpiar") }
            }
        )
    }

    selectedImageIndex?.let { index ->
        ImageViewer(
            images = images,
            initialIndex = index,
            favoriteUris = favoriteUris,
            onToggleFavorite = ::toggleFavorite,
            onDismiss = { selectedImageIndex = null },
            onSaved = {
                scope.launch { libraryImages = withContext(Dispatchers.IO) { loadImages(context) } }
            }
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
private fun EmptyGallery(modifier: Modifier = Modifier, isSearchResult: Boolean = false) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            if (isSearchResult) "No hay imágenes que coincidan con la búsqueda." else "Todavía no hay imágenes para mostrar.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ImageViewer(
    images: List<GalleryImage>,
    initialIndex: Int,
    favoriteUris: Set<String>,
    onToggleFavorite: (Uri) -> Unit,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ocrEngine = remember { TextRecognitionEngine() }
    val originalBackupStore = remember(context) { OriginalImageBackupStore(context) }
    var currentIndex by remember { mutableStateOf(initialIndex.coerceIn(images.indices)) }
    val image = images[currentIndex]
    var hasOriginalBackup by remember(image.uri) { mutableStateOf(originalBackupStore.hasBackup(image.uri)) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var restoringOriginal by remember { mutableStateOf(false) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var recognizedText by remember(image.uri) { mutableStateOf<String?>(null) }
    var scanning by remember(image.uri) { mutableStateOf(true) }
    var showText by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var exifDetails by remember(image.uri) { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(image.uri) {
        exifDetails = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(image.uri)?.use { stream ->
                    val exif = androidx.exifinterface.media.ExifInterface(stream)
                    buildMap {
                        fun addTag(label: String, tag: String) {
                            exif.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { put(label, it) }
                        }
                        addTag("Fabricante", androidx.exifinterface.media.ExifInterface.TAG_MAKE)
                        addTag("Modelo", androidx.exifinterface.media.ExifInterface.TAG_MODEL)
                        addTag("Lente", androidx.exifinterface.media.ExifInterface.TAG_LENS_MODEL)
                        addTag("Apertura", androidx.exifinterface.media.ExifInterface.TAG_F_NUMBER)
                        addTag("Exposición", androidx.exifinterface.media.ExifInterface.TAG_EXPOSURE_TIME)
                        addTag("ISO", androidx.exifinterface.media.ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                        addTag("Distancia focal", androidx.exifinterface.media.ExifInterface.TAG_FOCAL_LENGTH)
                        addTag("Flash", androidx.exifinterface.media.ExifInterface.TAG_FLASH)
                        exif.latLong?.let { coordinates ->
                            put("Coordenadas GPS", String.format(Locale.US, "%.5f, %.5f", coordinates[0], coordinates[1]))
                        }
                    }
                }.orEmpty()
            }.getOrDefault(emptyMap())
        }
    }
    var showControls by remember { mutableStateOf(true) }
    var horizontalDrag by remember { mutableStateOf(0f) }

    LaunchedEffect(image.uri) {
        recognizedText = null
        scanning = true
        try {
            recognizedText = ocrEngine.recognize(context, image.uri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            recognizedText = null
        } finally {
            scanning = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black).pointerInput(currentIndex, images.size) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, amount -> horizontalDrag += amount },
                    onDragEnd = {
                        if (horizontalDrag < -65f && currentIndex < images.lastIndex) currentIndex++
                        else if (horizontalDrag > 65f && currentIndex > 0) currentIndex--
                        horizontalDrag = 0f
                    }
                )
            },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = image.uri,
                contentDescription = image.name,
                modifier = Modifier.fillMaxSize().clickable { showControls = !showControls },
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
            if (showControls) {
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                    Text("Cerrar", color = Color.White)
                }
                Row(modifier = Modifier.align(Alignment.TopEnd).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showEditor = true }) { Text("Editar", color = Color.White) }
                    if (hasOriginalBackup) {
                        TextButton(onClick = { restoreError = null; showRestoreConfirm = true }) {
                            Text("Restaurar", color = Color.White)
                        }
                    }
                    TextButton(onClick = { showDetails = true }) { Text("Detalles", color = Color.White) }
                }
                Column(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("${currentIndex + 1} / ${images.size}", color = Color.White)
                    val timestamp = image.dateTaken.takeIf { it > 0L } ?: image.dateAdded * 1000L
                    val dateLabel = if (timestamp > 0L) {
                        Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("d MMMM yyyy · HH:mm", Locale("es")))
                    } else "Fecha no disponible"
                    Text(dateLabel, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                }
                Row(modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = Color(0x99000000)) {
                        val isFavorite = image.uri.toString() in favoriteUris
                        IconButton(onClick = { onToggleFavorite(image.uri) }) {
                            Icon(
                                Icons.Outlined.Star,
                                contentDescription = if (isFavorite) "Quitar de favoritos" else "Añadir a favoritos",
                                tint = if (isFavorite) Color(0xFFFFD54F) else Color.White
                            )
                        }
                    }
                    if (scanning) {
                        Surface(shape = CircleShape, color = Color(0x99000000)) {
                            CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(22.dp), color = Color.White, strokeWidth = 2.dp)
                        }
                    } else if (!recognizedText.isNullOrBlank()) {
                        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xCC202020)) {
                            IconButton(onClick = { showText = true }) {
                                Icon(Icons.Outlined.TextFields, contentDescription = "Extraer texto", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        ImageEditorDialog(
            source = image.uri,
            onDismiss = { showEditor = false },
            onSaved = {
                showEditor = false
                hasOriginalBackup = originalBackupStore.hasBackup(image.uri)
                onSaved()
            }
        )
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { if (!restoringOriginal) showRestoreConfirm = false },
            title = { Text("Restaurar imagen original") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Se recuperará el archivo exacto que existía antes de la primera edición guardada. Se perderán los cambios aplicados desde entonces.")
                    restoreError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (restoringOriginal) CircularProgressIndicator()
                }
            },
            confirmButton = {
                TextButton(enabled = !restoringOriginal, onClick = {
                    restoringOriginal = true
                    restoreError = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { originalBackupStore.restore(image.uri) }
                        }
                        restoringOriginal = false
                        result.onSuccess {
                            hasOriginalBackup = false
                            showRestoreConfirm = false
                            onSaved()
                        }.onFailure { restoreError = it.message ?: "No se pudo restaurar el original." }
                    }
                }) { Text(if (restoringOriginal) "Restaurando…" else "Restaurar original") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }, enabled = !restoringOriginal) { Text("Cancelar") }
            }
        )
    }

    if (showDetails) {
        val timestamp = image.dateTaken.takeIf { it > 0L } ?: image.dateAdded * 1000L
        val dateText = if (timestamp > 0L) Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMMM yyyy · HH:mm", Locale("es"))) else "No disponible"
        val details = buildList {
            add("Nombre" to image.name)
            add("Fecha" to dateText)
            add("Álbum" to image.albumName)
            add("Formato" to (image.mimeType.ifBlank { "No disponible" }))
            if (image.width > 0 && image.height > 0) add("Dimensiones" to "${image.width} × ${image.height} px")
            if (image.size > 0) add("Tamaño" to String.format(Locale.getDefault(), "%.2f MB", image.size / 1048576.0))
            if (image.relativePath.isNotBlank()) add("Ubicación del archivo" to image.relativePath)
            exifDetails.forEach { (key, value) -> add(key to value) }
        }
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text("Detalles de la imagen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    details.forEach { (label, value) ->
                        Column {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    if (exifDetails.isEmpty()) Text("No hay más datos EXIF disponibles.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasOriginalBackup) {
                        TextButton(onClick = {
                            showDetails = false
                            restoreError = null
                            showRestoreConfirm = true
                        }) { Text("Restaurar original") }
                    }
                    TextButton(onClick = { showDetails = false }) { Text("Cerrar") }
                }
            }
        )
    }

    if (showText && !recognizedText.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { showText = false },
            title = { Text("Texto reconocido") },
            text = { SelectionContainer { Text(recognizedText.orEmpty()) } },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Texto de K-visor", recognizedText))
                    showText = false
                }) { Text("Copiar") }
            },
            dismissButton = { TextButton(onClick = { showText = false }) { Text("Cerrar") } }
        )
    }
}
private fun hasImagePermission(context: Context): Boolean = when {
    Build.VERSION.SDK_INT >= 34 ->
        context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    Build.VERSION.SDK_INT >= 33 ->
        context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
    else ->
        context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}


@Composable
private fun GalleryTile(
    image: GalleryImage,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    tall: Boolean = false
) {
    val tileShape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier.fillMaxWidth().height(if (tall) 224.dp else 150.dp)
            .clip(tileShape)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)), tileShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        AsyncImage(model = image.uri, contentDescription = image.name, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        if (selected) {
            Surface(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                Text("✓", modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Surface(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp), shape = CircleShape, color = Color(0x99000000)) {
            IconButton(onClick = onTogglePin, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.Star, contentDescription = if (isPinned) "Quitar del tablero" else "Guardar en tablero", tint = if (isPinned) Color(0xFFFFD54F) else Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun loadImages(context: Context): List<GalleryImage> {
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = buildList {
        add(MediaStore.Images.Media._ID)
        add(MediaStore.Images.Media.DISPLAY_NAME)
        add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        add(MediaStore.Images.Media.MIME_TYPE)
        add(MediaStore.Images.Media.SIZE)
        add(MediaStore.Images.Media.WIDTH)
        add(MediaStore.Images.Media.HEIGHT)
        add(MediaStore.Images.Media.DATE_TAKEN)
        add(MediaStore.Images.Media.DATE_ADDED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.Images.Media.RELATIVE_PATH)
    }.toTypedArray()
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
        val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        val mimeColumn = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
        val sizeColumn = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
        val widthColumn = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
        val heightColumn = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
        val dateColumn = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
        val addedColumn = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
        val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
        } else -1
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idColumn)
            images += GalleryImage(
                uri = ContentUris.withAppendedId(collection, id),
                name = cursor.getString(nameColumn).orEmpty(),
                albumName = cursor.getString(albumColumn)?.takeIf { it.isNotBlank() } ?: "Sin álbum",
                relativePath = if (pathColumn >= 0) cursor.getString(pathColumn).orEmpty() else "",
                mimeType = if (mimeColumn >= 0) cursor.getString(mimeColumn).orEmpty() else "",
                size = if (sizeColumn >= 0) cursor.getLong(sizeColumn) else 0L,
                width = if (widthColumn >= 0) cursor.getInt(widthColumn) else 0,
                height = if (heightColumn >= 0) cursor.getInt(heightColumn) else 0,
                dateTaken = if (dateColumn >= 0) cursor.getLong(dateColumn) else 0L,
                dateAdded = if (addedColumn >= 0) cursor.getLong(addedColumn) else 0L
            )
        }
    }
    return images
}
