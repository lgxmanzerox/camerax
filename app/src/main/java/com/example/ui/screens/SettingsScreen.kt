package com.example.ui.screens

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.camera.StabilizationMode
import com.example.camera.VideoProfile
import com.example.data.AspectGuide
import com.example.data.GridMode
import com.example.data.PeakingColor
import com.example.data.ProcessingEngine
import com.example.ui.CineLutViewModel
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBackground
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineOnAmber
import com.example.ui.theme.CineSafeGreen
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.TelemetryMonoFontFamily
import com.example.util.AppLogger

@Composable
fun SettingsScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler { viewModel.navigateBack() }

    val context = LocalContext.current
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeLens by viewModel.activeLens.collectAsStateWithLifecycle()
    val allLenses by viewModel.availableLenses.collectAsStateWithLifecycle()
    val logRev by AppLogger.revision.collectAsStateWithLifecycle()

    val extraDiag = remember(allLenses, activeLens) {
        buildString {
            appendLine("Lenses: ${allLenses.size}")
            activeLens?.let { l ->
                appendLine("Active: ${l.label} (id=${l.cameraId}) level=${l.hardwareLevelLabel}")
                appendLine("RAW=${l.supportsRaw} OIS=${l.supportsOis} EIS=${l.supportsEis} 4K30=${l.supports4k30} FHD60=${l.supports1080p60}")
                appendLine("ISO=${l.isoRange.first}-${l.isoRange.last} MaxPhoto=${l.maxPhotoSize.width}x${l.maxPhotoSize.height}")
            }
        }
    }

    val createLogDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val ok = AppLogger.writeReportToUri(context, uri, extraDiag)
            Toast.makeText(
                context,
                if (ok) "تم حفظ ملف السجل بنجاح" else "تعذر حفظ ملف السجل",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CineBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = { viewModel.navigateBack() },
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = CineTextPrimary)
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                color = CineTextPrimary
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader("التصوير ومعالجة الفلاتر")

            ToggleSettingRow(
                title = "دمج الفلتر داخل الصورة (Baked LUT)",
                subtitle = if (prefs.bakeLutOnCapture) "الصور تُحفظ جاهزة بنفس الفلتر المعروض مباشرة"
                else "عرض الفلتر للمعاينة فقط وحفظ الصورة الأصلية نظيفة",
                checked = prefs.bakeLutOnCapture,
                onCheckedChange = { viewModel.toggleBakeLut() },
                testTag = "setting_bake_lut"
            )

            OptionGroupCard(title = "محرك معالجة الفلاتر للصور (GPU / CPU)") {
                Text(
                    text = if (prefs.processingEngine == ProcessingEngine.GPU)
                        "يستخدم معالج الرسوميات GPU للدمج السريع والأقل حرارة، مع التحويل التلقائي لـ CPU عند تجاوز حدود الدقة."
                    else
                        "يستخدم المعالج CPU مباشرةً للدمج الاحتياطي (أبطأ، لكنه يعمل في كل الحالات).",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProcessingEngine.entries.forEach { engine ->
                        ChoiceChip(
                            label = engine.labelAr,
                            selected = prefs.processingEngine == engine,
                            onClick = { viewModel.setProcessingEngine(engine) },
                            testTag = "setting_engine_${engine.name.lowercase()}"
                        )
                    }
                }
            }

            ToggleSettingRow(
                title = "حفظ نسخة RAW (DNG) مع JPEG",
                subtitle = if (activeLens?.supportsRaw == true) "مدعوم على العدسة النشطة (${activeLens?.hardwareLevelLabel})"
                else "غير متاح حالياً على هذه العدسة أو في المعاينة المرجعية",
                checked = prefs.saveRawDng,
                onCheckedChange = { viewModel.toggleSaveRaw() },
                testTag = "setting_save_raw"
            )

            ToggleSettingRow(
                title = "تسجيل الصوت مع الفيديو",
                subtitle = "AAC 48kHz / 128kbps من الميكروفون",
                checked = prefs.recordAudio,
                onCheckedChange = { viewModel.toggleRecordAudio() },
                testTag = "setting_record_audio"
            )

            // Video Resolution / FPS selector
            OptionGroupCard(title = "دقة وإطارات الفيديو") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoProfile.entries.forEach { p ->
                        ChoiceChip(
                            label = p.label,
                            selected = uiState.manualSettings.videoProfile == p,
                            onClick = { viewModel.setVideoProfile(p) }
                        )
                    }
                }
            }

            OptionGroupCard(title = "تثبيت الصورة والفيديو (OIS / EIS)") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StabilizationMode.entries.forEach { m ->
                        ChoiceChip(
                            label = m.labelAr,
                            selected = prefs.stabilizationMode == m,
                            onClick = { viewModel.setStabilizationMode(m) }
                        )
                    }
                }
            }

            SectionHeader("أدوات المعاينة والتأطير")

            OptionGroupCard(title = "نسبة الإطار السينمائي (Aspect Guide)") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AspectGuide.entries.forEach { a ->
                        ChoiceChip(
                            label = a.label,
                            selected = prefs.aspectGuide == a,
                            onClick = { viewModel.setAspectGuide(a) }
                        )
                    }
                }
            }

            OptionGroupCard(title = "شبكة التكوين (Grid)") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GridMode.entries.forEach { g ->
                        ChoiceChip(
                            label = g.labelAr,
                            selected = prefs.gridMode == g,
                            onClick = { viewModel.setGridMode(g) }
                        )
                    }
                }
            }

            OptionGroupCard(title = "لون Focus Peaking") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeakingColor.entries.forEach { c ->
                        ChoiceChip(
                            label = c.labelAr,
                            selected = prefs.peakingColor == c,
                            onClick = { viewModel.setPeakingColor(c) }
                        )
                    }
                }
            }

            SectionHeader("تشخيص عتاد الكاميرا (Camera2)")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CineSurface)
                    .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DiagRow("الجهاز", "${Build.MANUFACTURER} ${Build.MODEL}")
                DiagRow("نظام أندرويد", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                DiagRow("عدد العدسات المكتشفة", "${allLenses.size}")
                activeLens?.let { lens ->
                    DiagRow("العدسة النشطة", "${lens.label} (ID ${lens.cameraId})")
                    DiagRow("مستوى Camera2", lens.hardwareLevelLabel, highlight = true)
                    DiagRow("دعم RAW / DNG", if (lens.supportsRaw) "مدعوم" else "غير مدعوم")
                    DiagRow("نطاق ISO", "${lens.isoRange.first} – ${lens.isoRange.last}")
                    DiagRow("دعم 4K @ 30fps", if (lens.supports4k30) "نعم" else "لا")
                    DiagRow("دعم 1080p @ 60fps", if (lens.supports1080p60) "نعم" else "لا")
                    DiagRow("تثبيت بصري (OIS)", if (lens.supportsOis) "مدعوم" else "غير مدعوم")
                    DiagRow("تثبيت إلكتروني (EIS)", if (lens.supportsEis) "مدعوم" else "غير مدعوم")
                    DiagRow("أقصى دقة صور", "${lens.maxPhotoSize.width}×${lens.maxPhotoSize.height}")
                } ?: DiagRow("حالة العدسة", "لم يتم اكتشاف كاميرا في هذه البيئة")
            }

            SectionHeader("سجل الأخطاء والتشخيص (ملف للرفع)")

            val logSizeKb = remember(logRev) { AppLogger.getFileSizeBytes() / 1024f }
            val recentLogs = remember(logRev) { AppLogger.getRecentLines(24) }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CineSurface)
                    .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "يحفظ أخطاء الكاميرا والفيديو والانهيارات محلياً",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineTextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "%.1f KB".format(logSizeKb),
                        fontFamily = TelemetryMonoFontFamily,
                        fontSize = 11.sp,
                        color = CineAmber,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineBackground)
                        .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        text = recentLogs.ifBlank { "لا توجد أخطاء مسجّلة حتى الآن." },
                        fontFamily = TelemetryMonoFontFamily,
                        fontSize = 9.5.sp,
                        lineHeight = 14.sp,
                        color = CineTextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val saved = AppLogger.exportToDownloads(context, extraDiag)
                                Toast.makeText(
                                    context,
                                    if (saved != null) "تم الحفظ في التنزيلات: ${saved.second}" else "تعذر الحفظ، جرب المشاركة",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                createLogDocLauncher.launch(AppLogger.suggestedFileName())
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_log_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حفظ ملف .txt", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            val report = AppLogger.buildReportText(extraDiag)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, AppLogger.suggestedFileName())
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            context.startActivity(Intent.createChooser(share, "مشاركة سجل الأخطاء"))
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("share_log_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = "مشاركة السجل", tint = CineTextPrimary, modifier = Modifier.size(16.dp))
                    }

                    OutlinedButton(
                        onClick = {
                            AppLogger.clear()
                            Toast.makeText(context, "تم مسح السجل", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("clear_log_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "مسح السجل", tint = CineTextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = CineAmber,
        modifier = Modifier.padding(top = 6.dp)
    )
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = CineTextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CineOnAmber,
                checkedTrackColor = CineAmber,
                uncheckedThumbColor = CineTextSecondary,
                uncheckedTrackColor = CineSurfaceElevated
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun OptionGroupCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary, fontWeight = FontWeight.Medium)
        content()
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String? = null
) {
    Box(
        modifier = Modifier
            .let { if (testTag != null) it.testTag(testTag) else it }
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) CineAmber else CineSurfaceElevated)
            .border(1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = TelemetryMonoFontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) CineOnAmber else CineTextPrimary
        )
    }
}

@Composable
private fun DiagRow(label: String, value: String, highlight: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = CineTextSecondary)
        Text(
            text = value,
            fontFamily = TelemetryMonoFontFamily,
            fontSize = 11.sp,
            color = if (highlight) CineSafeGreen else CineTextPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}
