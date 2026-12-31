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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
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

@Composable
fun LutLibraryScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler { viewModel.navigateBack() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allLooks by viewModel.allLooks.collectAsStateWithLifecycle()
    val importedLuts by viewModel.importedLuts.collectAsStateWithLifecycle()
    val thumbs by viewModel.thumbnailCache.collectAsStateWithLifecycle()

    // Zero-permission SAF picker for external .cube 3D LUT files
    val cubePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val guessName = uri.lastPathSegment?.substringAfterLast('/') ?: "Custom.cube"
            viewModel.importCubeFile(uri, guessName)
        }
    }

    val filtered = remember(allLooks, uiState.libraryCategory, uiState.libraryQuery) {
        allLooks.filter { look ->
            val catOk = uiState.libraryCategory == LookCategory.ALL || look.category == uiState.libraryCategory
            val q = uiState.libraryQuery.trim()
            val qOk = q.isEmpty() ||
                look.name.contains(q, ignoreCase = true) ||
                look.shortCode.contains(q, ignoreCase = true) ||
                look.descriptionAr.contains(q, ignoreCase = true)
            catOk && qOk
        }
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                    color = CineTextPrimary
                )
                Text(
                    text = "20 محاكاة Fujifilm • 11 فلتر سينما • ${importedLuts.size} ملف .cube",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextSecondary
                )
            }
            Button(
                onClick = { cubePicker.launch(arrayOf("*/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("import_cube_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text(stringResource(R.string.import_cube), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Search box
        OutlinedTextField(
            value = uiState.libraryQuery,
            onValueChange = { viewModel.setLibraryQuery(it) },
            placeholder = { Text("ابحث: Velvia, Classic Neg, ACROS, Teal...", color = CineTextMuted, fontSize = 12.sp) },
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

        // Category tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LookCategory.entries.forEach { cat ->
                val count = if (cat == LookCategory.ALL) allLooks.size else allLooks.count { it.category == cat }
                val selected = uiState.libraryCategory == cat
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) CineAmber else CineSurfaceElevated)
                        .border(1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { viewModel.setLibraryCategory(cat) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = cat.labelAr,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) CineOnAmber else CineTextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                    Text(
                        text = "$count",
                        fontFamily = TelemetryMonoFontFamily,
                        fontSize = 10.sp,
                        color = if (selected) CineOnAmber.copy(alpha = 0.8f) else CineTextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.FilterVintage, contentDescription = null, tint = CineTextMuted, modifier = Modifier.size(40.dp))
                    Text(
                        text = when (uiState.libraryCategory) {
                            LookCategory.USER_RECIPE -> "لا توجد وصفات محفوظة بعد. افتح محرر الوصفة لحفظ وصفتك الخاصة!"
                            LookCategory.CUSTOM_CUBE -> "اضغط «استيراد .cube» لإضافة أي ملف 3D LUT احترافي من جوالك."
                            else -> "لا توجد نتائج مطابقة للبحث."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineTextSecondary
                    )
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
                    val canDelete = look.recipeDbId != null || look.isCustomCube
                    LutLibraryCard(
                        look = look,
                        thumbBitmap = thumbs[look.id],
                        selected = isSelected,
                        onSelect = {
                            viewModel.selectLook(look)
                            viewModel.navigateBack()
                        },
                        onDelete = if (canDelete) {
                            {
                                val rId = look.recipeDbId
                                if (rId != null) {
                                    viewModel.deleteRecipe(rId)
                                } else {
                                    importedLuts.find { "cube_${it.id}" == look.id }?.let {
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
}

@Composable
private fun LutLibraryCard(
    look: FilmLook,
    thumbBitmap: android.graphics.Bitmap?,
    selected: Boolean,
    onSelect: () -> Unit,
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

            // Code badge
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = look.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) CineAmber else CineTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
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
            Text(
                text = look.descriptionAr,
                style = MaterialTheme.typography.bodySmall,
                color = CineTextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
