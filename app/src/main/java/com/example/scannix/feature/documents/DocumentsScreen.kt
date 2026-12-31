package com.example.scannix.feature.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.common.DateFormatter
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.database.FolderEntity
import com.example.scannix.core.designsystem.ScannixConfirmDialog
import com.example.scannix.core.designsystem.ScannixDocumentRow
import com.example.scannix.core.designsystem.ScannixEmptyState
import com.example.scannix.core.strings.LocalScannixStrings

enum class DocFilter(val label: String) {
    ALL("All"),
    RECENT("Recent"),
    IMAGES("Images"),
    PDFS("PDFs"),
    FAVORITES("Favorites")
}

enum class DocSort(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name (A-Z)"),
    SIZE_DESC("Largest"),
    TYPE("File Type")
}

@Composable
fun DocumentsScreen(
    documents: List<DocumentEntity>,
    folders: List<FolderEntity>,
    onOpenDocument: (DocumentEntity) -> Unit,
    onToggleFavorite: (DocumentEntity) -> Unit,
    onRenameDocument: (DocumentEntity, String) -> Unit,
    onDeleteDocuments: (List<DocumentEntity>) -> Unit,
    onShareDocuments: (List<DocumentEntity>) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFolder: (FolderEntity) -> Unit,
    onMoveToFolder: (List<Long>, Long?) -> Unit,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalScannixStrings.current
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(DocFilter.ALL) }
    var sortOption by remember { mutableStateOf(DocSort.DATE_DESC) }
    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }

    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
    }

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var detailsTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var menuTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var deleteConfirmDocs by remember { mutableStateOf<List<DocumentEntity>?>(null) }
    var moveTargetIds by remember { mutableStateOf<List<Long>?>(null) }

    val filteredDocs = remember(documents, searchQuery, activeFilter, sortOption, selectedFolderId) {
        val base = documents.filter { doc ->
            val matchesQuery = searchQuery.isBlank() ||
                doc.name.contains(searchQuery, ignoreCase = true) ||
                (doc.ocrText?.contains(searchQuery, ignoreCase = true) == true)
            val matchesFolder = selectedFolderId == null || doc.folderId == selectedFolderId
            val matchesFilter = when (activeFilter) {
                DocFilter.ALL -> true
                DocFilter.RECENT -> true
                DocFilter.IMAGES -> doc.type == DocumentType.IMAGE
                DocFilter.PDFS -> doc.type == DocumentType.PDF
                DocFilter.FAVORITES -> doc.isFavorite
            }
            matchesQuery && matchesFolder && matchesFilter
        }
        val sorted = when (sortOption) {
            DocSort.DATE_DESC -> base.sortedByDescending { it.updatedAt }
            DocSort.NAME_ASC -> base.sortedBy { it.name.lowercase() }
            DocSort.SIZE_DESC -> base.sortedByDescending { it.sizeBytes }
            DocSort.TYPE -> base.sortedWith(compareBy({ it.type.name }, { -it.updatedAt }))
        }
        if (activeFilter == DocFilter.RECENT) sorted.take(12) else sorted
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header or Selection Toolbar
        if (selectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        selectionMode = false
                        selectedIds = emptySet()
                    }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel selection")
                    }
                    Text(
                        text = "${selectedIds.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        selectedIds = if (selectedIds.size == filteredDocs.size) emptySet()
                        else filteredDocs.map { it.id }.toSet()
                    }) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Select all")
                    }
                    IconButton(onClick = {
                        if (selectedIds.isNotEmpty()) moveTargetIds = selectedIds.toList()
                    }) {
                        Icon(Icons.Rounded.DriveFileMove, contentDescription = "Move to folder")
                    }
                    IconButton(onClick = {
                        val picked = documents.filter { it.id in selectedIds }
                        if (picked.isNotEmpty()) onShareDocuments(picked)
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share selected")
                    }
                    IconButton(onClick = {
                        val picked = documents.filter { it.id in selectedIds }
                        if (picked.isNotEmpty()) deleteConfirmDocs = picked
                    }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete selected")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.navDocuments,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        selectionMode = true
                        selectedIds = emptySet()
                    },
                    modifier = Modifier.testTag("docs_multiselect_btn")
                ) {
                    Icon(Icons.Rounded.SelectAll, contentDescription = "Multi-select")
                }
                IconButton(
                    onClick = { showCreateFolderDialog = true },
                    modifier = Modifier.testTag("docs_new_folder_btn")
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = strings.newFolder)
                }
                IconButton(
                    onClick = { showSortMenu = true },
                    modifier = Modifier.testTag("docs_sort_btn")
                ) {
                    Icon(Icons.Rounded.Sort, contentDescription = "Sort documents")
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        DocSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        fontWeight = if (option == sortOption) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    sortOption = option
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // Search Box
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(strings.searchHint) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("docs_search_input")
        )

        // Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DocFilter.entries.forEach { filter ->
                val label = when (filter) {
                    DocFilter.ALL -> strings.allDocs
                    DocFilter.RECENT -> strings.recent
                    DocFilter.IMAGES -> strings.images
                    DocFilter.PDFS -> strings.pdfs
                    DocFilter.FAVORITES -> strings.favorites
                }
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { activeFilter = filter },
                    label = { Text(label) },
                    modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                )
            }
        }

        // Folder Chips Row
        if (folders.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFolderId == null,
                    onClick = { selectedFolderId = null },
                    label = { Text("All Folders") }
                )
                folders.forEach { folder ->
                    FilterChip(
                        selected = selectedFolderId == folder.id,
                        onClick = {
                            selectedFolderId = if (selectedFolderId == folder.id) null else folder.id
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(folder.name) }
                    )
                }
            }
        }

        // Documents List
        if (filteredDocs.isEmpty()) {
            ScannixEmptyState(
                title = if (searchQuery.isNotBlank()) "No matching documents" else strings.emptyDocsTitle,
                subtitle = if (searchQuery.isNotBlank()) "Try another search term or clear filters." else strings.emptyDocsSubtitle,
                actionLabel = if (searchQuery.isBlank()) strings.scanDocument else null,
                onAction = if (searchQuery.isBlank()) onScanClick else null
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredDocs, key = { it.id }) { doc ->
                    val isSelected = doc.id in selectedIds
                    ScannixDocumentRow(
                        document = doc,
                        selected = isSelected,
                        selectionMode = selectionMode,
                        onClick = {
                            if (selectionMode) {
                                selectedIds = if (isSelected) selectedIds - doc.id else selectedIds + doc.id
                            } else {
                                onOpenDocument(doc)
                            }
                        },
                        onToggleFavorite = { onToggleFavorite(doc) },
                        onMoreClick = { menuTarget = doc }
                    )
                }
            }
        }
    }

    // Per-document Action Sheet Dialog
    menuTarget?.let { doc ->
        AlertDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text(doc.name, style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { menuTarget = null; onOpenDocument(doc) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Open Preview", modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = {
                        menuTarget = null
                        renameTarget = doc
                        renameDraft = doc.name
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Rename", modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = {
                        menuTarget = null
                        moveTargetIds = listOf(doc.id)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Move to Folder", modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = {
                        menuTarget = null
                        detailsTarget = doc
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("File Details", modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = {
                        menuTarget = null
                        onShareDocuments(listOf(doc))
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Share", modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = {
                        menuTarget = null
                        deleteConfirmDocs = listOf(doc)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Delete", color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { menuTarget = null }) { Text("Close") }
            }
        )
    }

    // Create Folder Dialog
    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text(strings.newFolder) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFolderName.isNotBlank()) {
                            onCreateFolder(newFolderName.trim())
                            newFolderName = ""
                            showCreateFolderDialog = false
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Rename Dialog
    renameTarget?.let { doc ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Document") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val sanitized = FileNameSanitizer.sanitize(renameDraft, doc.name)
                    onRenameDocument(doc, sanitized)
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                OutlinedButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Move to Folder Dialog
    moveTargetIds?.let { ids ->
        AlertDialog(
            onDismissRequest = { moveTargetIds = null },
            title = { Text("Move to Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = {
                            onMoveToFolder(ids, null)
                            moveTargetIds = null
                            selectionMode = false
                            selectedIds = emptySet()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Root (No Folder)", modifier = Modifier.padding(14.dp))
                    }
                    folders.forEach { folder ->
                        Surface(
                            onClick = {
                                onMoveToFolder(ids, folder.id)
                                moveTargetIds = null
                                selectionMode = false
                                selectedIds = emptySet()
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(folder.name, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onDeleteFolder(folder) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete folder", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTargetIds = null }) { Text("Cancel") }
            }
        )
    }

    // File Details Dialog
    detailsTarget?.let { doc ->
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            title = { Text("Document Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailRow("Name", doc.name)
                    DetailRow("Type", doc.type.name)
                    DetailRow("Size", ByteFormatter.formatExactKb(doc.sizeBytes))
                    if (doc.width > 0 && doc.height > 0) {
                        DetailRow("Dimensions", FileNameSanitizer.formatDimensions(doc.width, doc.height))
                    }
                    if (doc.type == DocumentType.PDF) {
                        DetailRow("Pages", "${doc.pageCount}")
                    }
                    DetailRow("Created", DateFormatter.formatDateTime(doc.createdAt))
                    DetailRow("Modified", DateFormatter.formatDateTime(doc.updatedAt))
                }
            },
            confirmButton = {
                Button(onClick = { detailsTarget = null }) { Text("Done") }
            }
        )
    }

    // Delete Confirmation Dialog
    deleteConfirmDocs?.let { docs ->
        ScannixConfirmDialog(
            title = if (docs.size == 1) "Delete Document?" else "Delete ${docs.size} Documents?",
            message = "These files will be permanently removed from Scannix local storage. This cannot be undone.",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                onDeleteDocuments(docs)
                deleteConfirmDocs = null
                selectionMode = false
                selectedIds = emptySet()
            },
            onDismiss = { deleteConfirmDocs = null }
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
