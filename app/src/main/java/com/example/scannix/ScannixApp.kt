package com.example.scannix

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.navigation.ScannixRoutes
import com.example.scannix.core.strings.LocalScannixStrings
import com.example.scannix.core.strings.stringsFor
import com.example.scannix.feature.camera.OfflineCameraScannerScreen
import com.example.scannix.feature.compression.CompressionScreen
import com.example.scannix.feature.documents.DocumentPreviewScreen
import com.example.scannix.feature.documents.DocumentsScreen
import com.example.scannix.feature.editor.ImageEditorScreen
import com.example.scannix.feature.editor.PerspectiveCropScreen
import com.example.scannix.feature.home.HomeScreen
import com.example.scannix.feature.idscanner.IdScannerScreen
import com.example.scannix.feature.ocr.OcrScreen
import com.example.scannix.feature.pdf.PdfCreatorScreen
import com.example.scannix.feature.pdf.PdfToolkitScreen
import com.example.scannix.feature.settings.PrivacyInfoScreen
import com.example.scannix.feature.settings.SettingsScreen
import com.example.scannix.feature.tools.ToolsHubScreen
import kotlinx.coroutines.launch

@Composable
fun ScannixApp(viewModel: ScannixViewModel) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val recentDocuments by viewModel.recentDocuments.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()

    val localized = remember(settings.language) { stringsFor(settings.language) }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun launchDocumentScanner() {
        navController.navigate(ScannixRoutes.CAMERA_SCANNER)
    }

    // Zero-permission Android Photo Picker
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                viewModel.importGalleryImages(uris).onSuccess { ids ->
                    showMessage("Imported ${ids.size} image(s) to library.")
                    if (ids.size == 1) {
                        navController.navigate(ScannixRoutes.preview(ids.first()))
                    }
                }.onFailure {
                    showMessage("Import failed: ${it.message}")
                }
            }
        }
    }

    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route
    val showBottomBar = currentRoute in setOf(
        ScannixRoutes.HOME,
        ScannixRoutes.DOCUMENTS,
        ScannixRoutes.TOOLS,
        ScannixRoutes.SETTINGS
    )

    CompositionLocalProvider(LocalScannixStrings provides localized) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentRoute == ScannixRoutes.HOME,
                            onClick = {
                                navController.navigate(ScannixRoutes.HOME) {
                                    popUpTo(ScannixRoutes.HOME) { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentRoute == ScannixRoutes.HOME) Icons.Rounded.Home else Icons.Outlined.Home,
                                    contentDescription = localized.navHome
                                )
                            },
                            label = { Text(localized.navHome) },
                            modifier = Modifier.testTag("nav_home")
                        )
                        NavigationBarItem(
                            selected = currentRoute == ScannixRoutes.DOCUMENTS,
                            onClick = {
                                navController.navigate(ScannixRoutes.DOCUMENTS) {
                                    popUpTo(ScannixRoutes.HOME)
                                    launchSingleTop = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentRoute == ScannixRoutes.DOCUMENTS) Icons.Rounded.Folder else Icons.Outlined.Folder,
                                    contentDescription = localized.navDocuments
                                )
                            },
                            label = { Text(localized.navDocuments) },
                            modifier = Modifier.testTag("nav_documents")
                        )
                        NavigationBarItem(
                            selected = currentRoute == ScannixRoutes.TOOLS,
                            onClick = {
                                navController.navigate(ScannixRoutes.TOOLS) {
                                    popUpTo(ScannixRoutes.HOME)
                                    launchSingleTop = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentRoute == ScannixRoutes.TOOLS) Icons.Rounded.Build else Icons.Outlined.Build,
                                    contentDescription = localized.navTools
                                )
                            },
                            label = { Text(localized.navTools) },
                            modifier = Modifier.testTag("nav_tools")
                        )
                        NavigationBarItem(
                            selected = currentRoute == ScannixRoutes.SETTINGS,
                            onClick = {
                                navController.navigate(ScannixRoutes.SETTINGS) {
                                    popUpTo(ScannixRoutes.HOME)
                                    launchSingleTop = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentRoute == ScannixRoutes.SETTINGS) Icons.Rounded.Settings else Icons.Outlined.Settings,
                                    contentDescription = localized.navSettings
                                )
                            },
                            label = { Text(localized.navSettings) },
                            modifier = Modifier.testTag("nav_settings")
                        )
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = ScannixRoutes.HOME,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(ScannixRoutes.HOME) {
                    HomeScreen(
                        recentDocuments = recentDocuments,
                        storageStats = storageStats,
                        totalDocsCount = documents.size,
                        onScanClick = { launchDocumentScanner() },
                        onImportClick = {
                            importPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onCompressClick = { navController.navigate(ScannixRoutes.compress()) },
                        onCreatePdfClick = { navController.navigate(ScannixRoutes.PDF_CREATOR) },
                        onIdScanClick = { navController.navigate(ScannixRoutes.ID_SCANNER) },
                        onOcrClick = { navController.navigate(ScannixRoutes.ocr()) },
                        onMergePdfClick = { navController.navigate(ScannixRoutes.pdfToolkit("merge")) },
                        onViewAllDocs = {
                            navController.navigate(ScannixRoutes.DOCUMENTS) {
                                popUpTo(ScannixRoutes.HOME)
                                launchSingleTop = true
                            }
                        },
                        onOpenDocument = { doc -> navController.navigate(ScannixRoutes.preview(doc.id)) },
                        onToggleFavorite = viewModel::toggleFavorite
                    )
                }

                composable(ScannixRoutes.DOCUMENTS) {
                    DocumentsScreen(
                        documents = documents,
                        folders = folders,
                        onOpenDocument = { doc -> navController.navigate(ScannixRoutes.preview(doc.id)) },
                        onToggleFavorite = viewModel::toggleFavorite,
                        onRenameDocument = viewModel::renameDocument,
                        onDeleteDocuments = viewModel::deleteDocuments,
                        onShareDocuments = viewModel::shareDocuments,
                        onCreateFolder = viewModel::createFolder,
                        onDeleteFolder = viewModel::deleteFolder,
                        onMoveToFolder = viewModel::moveToFolder,
                        onScanClick = { launchDocumentScanner() }
                    )
                }

                composable(ScannixRoutes.TOOLS) {
                    ToolsHubScreen(
                        onScanClick = { launchDocumentScanner() },
                        onCompressClick = { navController.navigate(ScannixRoutes.compress()) },
                        onCreatePdfClick = { navController.navigate(ScannixRoutes.PDF_CREATOR) },
                        onIdScanClick = { navController.navigate(ScannixRoutes.ID_SCANNER) },
                        onOcrClick = { navController.navigate(ScannixRoutes.ocr()) },
                        onPdfToolClick = { tool -> navController.navigate(ScannixRoutes.pdfToolkit(tool)) }
                    )
                }

                composable(ScannixRoutes.SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        storageStats = storageStats,
                        onThemeChange = viewModel::setThemeMode,
                        onLanguageChange = viewModel::setLanguage,
                        onScanQualityChange = viewModel::setScanQuality,
                        onImageFormatChange = viewModel::setImageFormat,
                        onCompressionTargetChange = viewModel::setCompressionTarget,
                        onPdfSizeChange = viewModel::setPdfSize,
                        onPdfOrientationChange = viewModel::setPdfOrientation,
                        onAutoSaveChange = viewModel::setAutoSave,
                        onMaxScanPagesChange = viewModel::setMaxScanPages,
                        onGalleryImportChange = viewModel::setGalleryImport,
                        onAppLockChange = viewModel::setAppLock,
                        onAutoCaptureChange = viewModel::setAutoCaptureEnabled,
                        onScannerGridChange = viewModel::setShowScannerGrid,
                        onClearTempFiles = {
                            viewModel.clearTempFiles { freed ->
                                showMessage("Cleared ${ByteFormatter.formatBytes(freed)} of temporary files.")
                            }
                        },
                        onOpenPrivacy = { navController.navigate(ScannixRoutes.PRIVACY) }
                    )
                }

                composable(ScannixRoutes.PRIVACY) {
                    PrivacyInfoScreen(onBack = { navController.popBackStack() })
                }

                composable(
                    route = ScannixRoutes.PREVIEW,
                    arguments = listOf(navArgument("docId") { type = NavType.LongType })
                ) { entry ->
                    val docId = entry.arguments?.getLong("docId") ?: -1L
                    val doc = documents.find { it.id == docId }
                    DocumentPreviewScreen(
                        document = doc,
                        pdfEngine = viewModel.container.pdfEngine,
                        fileStorage = viewModel.container.fileStorage,
                        onBack = { navController.popBackStack() },
                        onToggleFavorite = viewModel::toggleFavorite,
                        onDelete = viewModel::deleteDocument,
                        onOpenEditor = { id -> navController.navigate(ScannixRoutes.editor(id)) },
                        onOpenPerspectiveCrop = { id -> navController.navigate(ScannixRoutes.perspectiveCrop(id)) },
                        onOpenCompress = { id -> navController.navigate(ScannixRoutes.compress(id)) },
                        onOpenOcr = { id -> navController.navigate(ScannixRoutes.ocr(id)) },
                        onOpenPdfTools = { id -> navController.navigate(ScannixRoutes.pdfToolkit("merge", id)) },
                        onShowMessage = ::showMessage
                    )
                }

                composable(
                    route = ScannixRoutes.EDITOR,
                    arguments = listOf(navArgument("docId") { type = NavType.LongType })
                ) { entry ->
                    val docId = entry.arguments?.getLong("docId") ?: -1L
                    val doc = documents.find { it.id == docId }
                    ImageEditorScreen(
                        document = doc,
                        fileStorage = viewModel.container.fileStorage,
                        onSaveNewDocument = viewModel::saveDocument,
                        onOpenPerspectiveCrop = { id -> navController.navigate(ScannixRoutes.perspectiveCrop(id)) },
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(
                    route = ScannixRoutes.PERSPECTIVE_CROP,
                    arguments = listOf(navArgument("docId") { type = NavType.LongType })
                ) { entry ->
                    val docId = entry.arguments?.getLong("docId") ?: -1L
                    val doc = documents.find { it.id == docId }
                    PerspectiveCropScreen(
                        sourceFile = doc?.let { java.io.File(it.filePath) },
                        sourceDisplayName = doc?.name ?: "Document",
                        fileStorage = viewModel.container.fileStorage,
                        saveAsNewDocument = true,
                        onSaveNewDocument = viewModel::saveDocument,
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(
                    route = ScannixRoutes.COMPRESS,
                    arguments = listOf(navArgument("docId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    val docId = entry.arguments?.getString("docId")?.toLongOrNull()
                    val doc = docId?.let { id -> documents.find { it.id == id } }
                    CompressionScreen(
                        initialDocument = doc,
                        defaultTargetKb = settings.defaultCompressionTargetKb,
                        fileStorage = viewModel.container.fileStorage,
                        onSaveCompressed = viewModel::saveDocument,
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(ScannixRoutes.PDF_CREATOR) {
                    PdfCreatorScreen(
                        defaultSize = settings.defaultPdfPageSize,
                        defaultOrientation = settings.defaultPdfOrientation,
                        pdfEngine = viewModel.container.pdfEngine,
                        fileStorage = viewModel.container.fileStorage,
                        onSaveDocument = viewModel::saveDocument,
                        onOpenPreview = { id ->
                            navController.navigate(ScannixRoutes.preview(id)) {
                                popUpTo(ScannixRoutes.PDF_CREATOR) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(
                    route = ScannixRoutes.PDF_TOOLKIT,
                    arguments = listOf(
                        navArgument("tool") { type = NavType.StringType; defaultValue = "merge" },
                        navArgument("docId") { type = NavType.StringType; nullable = true; defaultValue = null }
                    )
                ) { entry ->
                    val tool = entry.arguments?.getString("tool") ?: "merge"
                    val docId = entry.arguments?.getString("docId")?.toLongOrNull()
                    val doc = docId?.let { id -> documents.find { it.id == id } }
                    PdfToolkitScreen(
                        initialTool = tool,
                        initialDocument = doc,
                        pdfEngine = viewModel.container.pdfEngine,
                        fileStorage = viewModel.container.fileStorage,
                        onSaveDocument = viewModel::saveDocument,
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(
                    route = ScannixRoutes.OCR,
                    arguments = listOf(navArgument("docId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    val docId = entry.arguments?.getString("docId")?.toLongOrNull()
                    val doc = docId?.let { id -> documents.find { it.id == id } }
                    OcrScreen(
                        initialDocument = doc,
                        fileStorage = viewModel.container.fileStorage,
                        onSaveOcrToDocument = viewModel::saveOcrText,
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(ScannixRoutes.CAMERA_SCANNER) {
                    OfflineCameraScannerScreen(
                        fileStorage = viewModel.container.fileStorage,
                        maxPages = settings.maxScanPages,
                        initialAutoCapture = settings.autoCaptureEnabled,
                        initialShowGrid = settings.showScannerGrid,
                        onAutoCapturePrefChange = viewModel::setAutoCaptureEnabled,
                        onGridPrefChange = viewModel::setShowScannerGrid,
                        onSaveImages = viewModel::saveCapturedBatchAsImages,
                        onSavePdf = viewModel::saveCapturedBatchAsPdf,
                        onOpenGalleryImport = {
                            importPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onSavedOpenPreview = { id ->
                            navController.navigate(ScannixRoutes.preview(id)) {
                                popUpTo(ScannixRoutes.CAMERA_SCANNER) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }

                composable(ScannixRoutes.ID_SCANNER) {
                    IdScannerScreen(
                        fileStorage = viewModel.container.fileStorage,
                        pdfEngine = viewModel.container.pdfEngine,
                        onSaveDocument = viewModel::saveDocument,
                        onOpenPreview = { id ->
                            navController.navigate(ScannixRoutes.preview(id)) {
                                popUpTo(ScannixRoutes.ID_SCANNER) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onShowMessage = ::showMessage
                    )
                }
            }
        }
    }
}
