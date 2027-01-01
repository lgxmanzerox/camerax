package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.lut.LutGlView
import com.example.ui.AppScreen
import com.example.ui.CineLutViewModel
import com.example.ui.components.SplitCompareOverlay
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBackground
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineOnAmber
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.CineVoid
import com.example.ui.theme.TelemetryMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun GalleryStudioScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler { viewModel.navigateBack() }

    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val allLooks by viewModel.allLooks.collectAsStateWithLifecycle()
    val capturedPhotos by viewModel.capturedPhotos.collectAsStateWithLifecycle()
    val activeLutStrip by viewModel.activeLutStrip.collectAsStateWithLifecycle()
    val refBitmap by viewModel.referenceBitmap.collectAsStateWithLifecycle()
    val thumbs by viewModel.thumbnailCache.collectAsStateWithLifecycle()

    var glViewRef by remember { mutableStateOf<LutGlView?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadStudioPhoto(uri)
        }
    }

    val activeBitmap = uiState.studioBitmap ?: refBitmap

    LaunchedEffect(activeLutStrip, glViewRef) {
        activeLutStrip?.let { glViewRef?.setLutStrip(it.bitmap, it.size) }
    }
    LaunchedEffect(activeBitmap, glViewRef) {
        activeBitmap?.let { glViewRef?.setStaticSourceBitmap(it) }
    }
    val glParams = remember(uiState.adjustments, uiState.splitCompareEnabled, uiState.splitPosition, uiState.activeLook, prefs) {
        viewModel.buildGlParams(prefs).copy(focusPeaking = false, showZebras = false, showFalseColor = false)
    }
    LaunchedEffect(glParams, glViewRef) {
        glViewRef?.setUseCameraSource(false)
        glViewRef?.updateParams(glParams)
    }
    DisposableEffect(glViewRef) {
        glViewRef?.onResume()
        onDispose { glViewRef?.onPause() }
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
                modifier = Modifier.testTag("studio_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = CineTextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.gallery_studio_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CineTextPrimary
                )
                Text(
                    text = if (uiState.studioBitmap != null) "لقطة محفوظة • ${uiState.activeLook.name}"
                    else "صورة مرجعية • ${uiState.activeLook.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val shareUri = uiState.studioPhotoUri ?: uiState.lastSavedUri
            if (shareUri != null) {
                IconButton(
                    onClick = {
                        try {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "مشاركة الصورة"))
                        } catch (_: Exception) {
                        }
                    },
                    modifier = Modifier.testTag("studio_share_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "مشاركة الصورة", tint = CineTextPrimary)
                }
            }
            IconButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.testTag("studio_pick_photo_button")
            ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "اختيار صورة من المعرض", tint = CineAmber)
            }
        }

        // Large live GPU-graded canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CineVoid)
                .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
        ) {
            AndroidView(
                factory = { ctx ->
                    LutGlView(ctx).apply {
                        glViewRef = this
                        setUseCameraSource(false)
                        activeLutStrip?.let { setLutStrip(it.bitmap, it.size) }
                        activeBitmap?.let { setStaticSourceBitmap(it) }
                        updateParams(glParams)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (uiState.studioIsLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CineVoid.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = CineAmber, strokeWidth = 3.dp)
                }
            }
            if (uiState.splitCompareEnabled) {
                SplitCompareOverlay(
                    splitPosition = uiState.splitPosition,
                    onSplitChange = { viewModel.setSplitPosition(it) }
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (uiState.splitCompareEnabled) CineAmber else CineVoid.copy(alpha = 0.78f))
                        .border(1.dp, if (uiState.splitCompareEnabled) CineAmber else CineBorder, RoundedCornerShape(8.dp))
                        .clickable { viewModel.toggleSplitCompare() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            Icons.Filled.Compare,
                            contentDescription = "مقارنة",
                            tint = if (uiState.splitCompareEnabled) CineOnAmber else CineTextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "قبل/بعد",
                            fontSize = 11.sp,
                            color = if (uiState.splitCompareEnabled) CineOnAmber else CineTextPrimary
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CineVoid.copy(alpha = 0.78f))
                        .border(1.dp, CineBorder, RoundedCornerShape(8.dp))
                        .clickable { viewModel.navigateTo(AppScreen.RECIPE_EDITOR) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = "تعديل الوصفة", tint = CineAmber, modifier = Modifier.size(16.dp))
                        Text("الوصفة", fontSize = 11.sp, color = CineAmber)
                    }
                }
            }
        }

        // Recent CineLUT Captures Filmstrip (zero permissions — queries only app's Pictures/CineLUT!)
        if (capturedPhotos.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(capturedPhotos, key = { it.uri.toString() }) { photo ->
                    val selected = uiState.studioPhotoUri == photo.uri
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(CineSurfaceElevated)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) CineAmber else CineBorder,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable { viewModel.loadStudioPhoto(photo.uri, navigateToStudio = false) }
                    ) {
                        AsyncImage(
                            model = photo.uri,
                            contentDescription = photo.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Intensity slider
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(CineSurface)
                .border(1.dp, CineBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("قوة الفلتر", style = MaterialTheme.typography.bodySmall, color = CineTextSecondary)
                Text(
                    "${(uiState.adjustments.intensity * 100).roundToInt()}%",
                    fontFamily = TelemetryMonoFontFamily,
                    fontSize = 11.sp,
                    color = CineAmber,
                    fontWeight = FontWeight.Bold
                )
            }
            Slider(
                value = uiState.adjustments.intensity,
                onValueChange = { v -> viewModel.updateAdjustments { it.copy(intensity = v) } },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Swipeable LUT strip
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(allLooks, key = { it.id }) { look ->
                LaunchedEffect(look.id) { viewModel.requestThumbnail(look) }
                val selected = uiState.activeLook.id == look.id
                Column(
                    modifier = Modifier
                        .width(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) CineAmber.copy(alpha = 0.2f) else CineSurface)
                        .border(if (selected) 2.dp else 1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { viewModel.selectLook(look) }
                        .padding(3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(CineSurfaceElevated)
                    ) {
                        thumbs[look.id]?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = look.name,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                    Text(
                        text = look.shortCode,
                        fontFamily = TelemetryMonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) CineAmber else CineTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Actions: Pick Photo + Export Full Resolution
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("studio_pick_button")
            ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp), tint = CineTextPrimary)
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.pick_photo_button), color = CineTextPrimary, fontSize = 12.sp)
            }
            Button(
                onClick = { viewModel.exportStudioPhoto() },
                enabled = !uiState.studioIsExporting,
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp)
                    .testTag("studio_export_button")
            ) {
                if (uiState.studioIsExporting) {
                    CircularProgressIndicator(color = CineOnAmber, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.export_photo_button), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
