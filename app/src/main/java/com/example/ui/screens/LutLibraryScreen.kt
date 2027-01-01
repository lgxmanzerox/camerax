package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.FilterListEntity
import com.example.lut.FilmLook
import com.example.lut.LookCategory
import com.example.ui.CineLutViewModel
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBackground
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineOnAmber
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineTallyRed
import com.example.ui.theme.CineTextMuted
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.CineVoid
import com.example.ui.theme.TelemetryMonoFontFamily

val LIST_PALETTE_HEX = listOf(
    0xFFFFA01CL, // Amber
    0xFF38BDF8L, // Sky
    0xFF10B981L, // Emerald
    0xFFF43F5EL, // Rose
    0xFFA78BFAL, // Violet
    0xFFFACC15L  // Gold
)

@Composable
fun LutLibraryScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler { viewModel.navigateBack() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allLooks by viewModel.allLooks.collectAsStateWithLifecycle()
    val filterLists by viewModel.filterLists.collectAsStateWithLifecycle()
    val importedLuts by viewModel.importedLuts.collectAsStateWithLifecycle()
    val savedRecipes by viewModel.savedRecipes.collectAsStateWithLifecycle()
    val thumbs by viewModel.thumbnailCache.collectAsStateWithLifecycle()

    var showCreateListDialog by remember { mutableStateOf(false) }
    var editingList by remember { mutableStateOf<FilterListEntity?>(null) }
    var movingLook by remember { mutableStateOf<FilmLook?>(null) }
    var pendingDeleteList by remember { mutableStateOf<FilterListEntity?>(null) }

    // Multi-file SAF picker for importing single or batch .cube 3D LUT files straight into the active list
    val cubePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val items = uris.map { uri ->
                val guess = uri.lastPathSegment?.substringAfterLast('/') ?: "Custom.cube"
                uri to guess
            }
            viewModel.importMultipleCubeFiles(items, targetListId = uiState.libraryListId)
        }
    }

    val selectedList = remember(filterLists, uiState.libraryListId) {
        filterLists.find { it.id == uiState.libraryListId }
    }

    val filtered = remember(allLooks, uiState.libraryCategory, uiState.libraryListId, uiState.libraryQuery) {
        val listId = uiState.libraryListId
        allLooks.filter { look ->
            val listOk = if (listId != null) {
                look.listId == listId
            } else {
                uiState.libraryCategory == LookCategory.ALL || look.category == uiState.libraryCategory
            }
            val q = uiState.libraryQuery.trim()
            val qOk = q.isEmpty() ||
                look.name.contains(q, ignoreCase = true) ||
                look.shortCode.contains(q, ignoreCase = true) ||
                look.descriptionAr.contains(q, ignoreCase = true)
            listOk && qOk
        }
    }

    val listNameMap = remember(filterLists) {
        filterLists.associate { it.id to it }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CineBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { viewModel.navigateBack() },
                modifier = Modifier.testTag("library_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "رجوع",
                    tint = CineTextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.lut_library_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CineTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${importedLuts.size} ملف .cube • ${savedRecipes.size} وصفة • ${filterLists.size} قائمة",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextSecondary
                )
            }
        }

        // Two primary actions: Import .cube (multi-file) & Build New Recipe
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { cubePicker.launch(arrayOf("*/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("import_cube_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(5.dp))
                Text(stringResource(R.string.import_cube), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { viewModel.openNewRecipeBuilder() },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("library_build_recipe_button")
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp), tint = CineAmber)
                Spacer(modifier = Modifier.size(5.dp))
                Text("بناء وصفة", fontSize = 12.sp, color = CineTextPrimary, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Search box
        OutlinedTextField(
            value = uiState.libraryQuery,
            onValueChange = { viewModel.setLibraryQuery(it) },
            placeholder = { Text("ابحث في فلاترك ووصفاتك...", color = CineTextMuted, fontSize = 12.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = CineTextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CineAmber,
                unfocusedBorderColor = CineBorder,
                focusedContainerColor = CineSurface,
                unfocusedContainerColor = CineSurface,
                focusedTextColor = CineTextPrimary,
                unfocusedTextColor = CineTextPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .testTag("library_search_input")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Categories + Custom Lists horizontal strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(LookCategory.ALL, LookCategory.CUSTOM_CUBE, LookCategory.USER_RECIPE).forEach { cat ->
                val count = if (cat == LookCategory.ALL) allLooks.size else allLooks.count { it.category == cat }
                val selected = uiState.libraryListId == null && uiState.libraryCategory == cat
                LibraryFilterChip(
                    label = cat.labelAr,
                    count = count,
                    dotColor = null,
                    selected = selected,
                    onClick = { viewModel.setLibraryCategory(cat) }
                )
            }

            filterLists.forEach { list ->
                val count = allLooks.count { it.listId == list.id }
                val selected = uiState.libraryListId == list.id
                LibraryFilterChip(
                    label = list.name,
                    count = count,
                    dotColor = Color(list.colorHex),
                    selected = selected,
                    onClick = { viewModel.setLibraryListFilter(list.id) }
                )
            }

            // New List chip
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CineSurface)
                    .border(1.dp, CineAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .clickable { showCreateListDialog = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("create_filter_list_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Filled.CreateNewFolder, contentDescription = "قائمة جديدة", tint = CineAmber, modifier = Modifier.size(16.dp))
                Text("قائمة جديدة", style = MaterialTheme.typography.bodySmall, color = CineAmber, fontWeight = FontWeight.SemiBold)
            }
        }

        // Rename / Delete bar for the active custom list
        if (selectedList != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CineSurface)
                    .border(1.dp, Color(selectedList.colorHex).copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(selectedList.colorHex))
                )
                Text(
                    text = "قائمة «${selectedList.name}»",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CineTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = { editingList = selectedList },
                    modifier = Modifier.testTag("edit_active_list_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "تعديل القائمة", tint = CineTextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = { pendingDeleteList = selectedList },
                    modifier = Modifier.testTag("delete_active_list_button")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "حذف القائمة", tint = CineTallyRed, modifier = Modifier.size(18.dp))
                }
            }
        } else {
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (filtered.isEmpty() || (allLooks.size == 1 && uiState.libraryListId == null && uiState.libraryCategory == LookCategory.ALL && uiState.libraryQuery.isBlank())) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.FilterVintage, contentDescription = null, tint = CineAmber.copy(alpha = 0.7f), modifier = Modifier.size(44.dp))
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = when {
                        selectedList != null -> "قائمة «${selectedList.name}» فارغة حالياً"
                        uiState.libraryCategory == LookCategory.USER_RECIPE -> "لا توجد وصفات محفوظة بعد"
                        uiState.libraryCategory == LookCategory.CUSTOM_CUBE -> "لا توجد ملفات .cube مستوردة بعد"
                        uiState.libraryQuery.isNotBlank() -> "لا توجد نتائج مطابقة للبحث"
                        else -> "مكتبتك جاهزة — بدون فلاتر مفروضة"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = CineTextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        selectedList != null -> "استورد ملفات .cube مباشرة هنا أو انقل أي فلتر باستخدام أيقونة المجلد على بطاقته."
                        else -> "استورد ملفات .cube (يمكن اختيار عدة ملفات معاً) أو ابنِ وصفاتك الخاصة في صانع الوصفات، ونظّمها في قوائم."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextSecondary,
                    textAlign = TextAlign.Center
                )
                // Still show the neutral Original card at top when in ALL view so user can select it
                if (allLooks.size == 1 && uiState.libraryListId == null && uiState.libraryCategory == LookCategory.ALL) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(modifier = Modifier.width(180.dp)) {
                        val neutral = allLooks.first()
                        LaunchedEffect(neutral.id) { viewModel.requestThumbnail(neutral) }
                        LutLibraryCard(
                            look = neutral,
                            thumbBitmap = thumbs[neutral.id],
                            listTag = null,
                            selected = uiState.activeLook.id == neutral.id,
                            onSelect = {
                                viewModel.selectLook(neutral)
                                viewModel.navigateBack()
                            },
                            onMoveToList = null,
                            onDelete = null
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filtered, key = { it.id }) { look ->
                    LaunchedEffect(look.id) { viewModel.requestThumbnail(look) }
                    val isSelected = uiState.activeLook.id == look.id
                    val canOrganize = !look.isNeutralBaseline
                    val listTag = look.listId?.let { listNameMap[it] }
                    LutLibraryCard(
                        look = look,
                        thumbBitmap = thumbs[look.id],
                        listTag = listTag,
                        selected = isSelected,
                        onSelect = {
                            viewModel.selectLook(look)
                            viewModel.navigateBack()
                        },
                        onMoveToList = if (canOrganize) { { movingLook = look } } else null,
                        onDelete = if (canOrganize) {
                            {
                                val rId = look.recipeDbId
                                if (rId != null) {
                                    viewModel.deleteRecipe(rId)
                                } else {
                                    importedLuts.find { it.id == look.cubeDbId }?.let {
                                        viewModel.deleteImportedLut(it)
                                    }
                                }
                            }
                        } else null
                    )
                }
            }
        }
    }

    if (showCreateListDialog) {
        FilterListEditorDialog(
            title = "إنشاء قائمة جديدة",
            initialName = "",
            initialColorHex = LIST_PALETTE_HEX[filterLists.size % LIST_PALETTE_HEX.size],
            confirmLabel = "إنشاء",
            onConfirm = { name, color ->
                viewModel.createFilterList(name, color)
                showCreateListDialog = false
            },
            onDismiss = { showCreateListDialog = false }
        )
    }

    editingList?.let { target ->
        FilterListEditorDialog(
            title = "تعديل القائمة",
            initialName = target.name,
            initialColorHex = target.colorHex,
            confirmLabel = "حفظ",
            onConfirm = { name, color ->
                viewModel.renameFilterList(target.id, name, color)
                editingList = null
            },
            onDismiss = { editingList = null }
        )
    }

    pendingDeleteList?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteList = null },
            containerColor = CineSurfaceElevated,
            title = { Text("حذف قائمة «${target.name}»؟", color = CineTextPrimary) },
            text = {
                Text(
                    "لن تُحذف أي فلاتر أو وصفات — ستنتقل فقط إلى «الكل» بدون قائمة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteFilterList(target.id)
                        pendingDeleteList = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CineTallyRed, contentColor = Color.White)
                ) {
                    Text("حذف القائمة")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteList = null }) {
                    Text("إلغاء", color = CineTextSecondary)
                }
            }
        )
    }

    movingLook?.let { target ->
        AssignListDialog(
            look = target,
            lists = filterLists,
            onAssign = { listId ->
                viewModel.moveLookToList(target, listId)
                movingLook = null
            },
            onCreateAndAssign = { name, color ->
                viewModel.createFilterList(name, color) { newId ->
                    viewModel.moveLookToList(target, newId)
                }
                movingLook = null
            },
            onDismiss = { movingLook = null }
        )
    }
}

@Composable
private fun LibraryFilterChip(
    label: String,
    count: Int,
    dotColor: Color?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) CineAmber else CineSurfaceElevated)
            .border(1.dp, if (selected) CineAmber else (dotColor?.copy(alpha = 0.55f) ?: CineBorder), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (selected) CineOnAmber else dotColor)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) CineOnAmber else CineTextPrimary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
        Text(
            text = "$count",
            fontFamily = TelemetryMonoFontFamily,
            fontSize = 10.sp,
            color = if (selected) CineOnAmber.copy(alpha = 0.8f) else CineTextSecondary
        )
    }
}

@Composable
private fun LutLibraryCard(
    look: FilmLook,
    thumbBitmap: android.graphics.Bitmap?,
    listTag: FilterListEntity?,
    selected: Boolean,
    onSelect: () -> Unit,
    onMoveToList: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) CineAmber else CineBorder,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onSelect)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(topStart = 13.dp, topEnd = 13.dp))
                .background(CineSurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap.asImageBitmap(),
                    contentDescription = look.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(look.badgeColor.copy(alpha = 0.4f))
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineVoid.copy(alpha = 0.82f))
                    .border(1.dp, look.badgeColor.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = look.shortCode,
                    fontFamily = TelemetryMonoFontFamily,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = look.badgeColor
                )
            }

            if (listTag != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CineVoid.copy(alpha = 0.82f))
                        .border(1.dp, Color(listTag.colorHex).copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Color(listTag.colorHex))
                    )
                    Text(
                        text = listTag.name,
                        fontSize = 9.sp,
                        color = CineTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(CineAmber),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Check, contentDescription = "محدد", tint = CineOnAmber, modifier = Modifier.size(15.dp))
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = look.name,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) CineAmber else CineTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = look.descriptionAr,
                style = MaterialTheme.typography.bodySmall,
                color = CineTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (onMoveToList != null || onDelete != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onMoveToList != null) {
                        IconButton(
                            onClick = onMoveToList,
                            modifier = Modifier.testTag("move_lut_${look.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DriveFileMove,
                                contentDescription = "نقل إلى قائمة",
                                tint = CineAmber,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (onDelete != null) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_lut_${look.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "حذف",
                                tint = CineTallyRed,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FilterListEditorDialog(
    title: String,
    initialName: String,
    initialColorHex: Long,
    confirmLabel: String,
    onConfirm: (name: String, colorHex: Long) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var colorHex by remember { mutableLongStateOf(initialColorHex) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CineSurfaceElevated,
        title = { Text(title, color = CineTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم القائمة (مثلاً: سفر، ليلي، بورتريه)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CineAmber,
                        unfocusedBorderColor = CineBorder,
                        focusedTextColor = CineTextPrimary,
                        unfocusedTextColor = CineTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LIST_PALETTE_HEX.forEach { hex ->
                        val picked = colorHex == hex
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (picked) 3.dp else 1.dp,
                                    color = if (picked) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { colorHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (picked) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = CineVoid, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name, colorHex) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber)
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء", color = CineTextSecondary)
            }
        }
    )
}

@Composable
private fun AssignListDialog(
    look: FilmLook,
    lists: List<FilterListEntity>,
    onAssign: (Long?) -> Unit,
    onCreateAndAssign: (name: String, colorHex: Long) -> Unit,
    onDismiss: () -> Unit
) {
    var creatingNew by remember { mutableStateOf(false) }
    var newListName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CineSurfaceElevated,
        title = { Text("تنظيم «${look.name}»", color = CineTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (look.listId == null) CineAmber.copy(alpha = 0.16f) else CineSurface)
                        .border(1.dp, if (look.listId == null) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { onAssign(null) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("بدون قائمة (الكل فقط)", color = CineTextPrimary, fontSize = 13.sp)
                    if (look.listId == null) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = CineAmber, modifier = Modifier.size(18.dp))
                    }
                }

                lists.forEach { list ->
                    val active = look.listId == list.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Color(list.colorHex).copy(alpha = 0.16f) else CineSurface)
                            .border(1.dp, if (active) Color(list.colorHex) else CineBorder, RoundedCornerShape(10.dp))
                            .clickable { onAssign(list.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, tint = Color(list.colorHex), modifier = Modifier.size(18.dp))
                        Text(list.name, color = CineTextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        if (active) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = CineAmber, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (creatingNew) {
                    OutlinedTextField(
                        value = newListName,
                        onValueChange = { newListName = it },
                        placeholder = { Text("اسم القائمة الجديدة", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (newListName.isNotBlank()) {
                                onCreateAndAssign(newListName, LIST_PALETTE_HEX[lists.size % LIST_PALETTE_HEX.size])
                            }
                        },
                        enabled = newListName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("إنشاء ونقل الفلتر إليها")
                    }
                } else {
                    TextButton(
                        onClick = { creatingNew = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, tint = CineAmber, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("إنشاء قائمة جديدة", color = CineAmber)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق", color = CineTextSecondary)
            }
        }
    )
}
