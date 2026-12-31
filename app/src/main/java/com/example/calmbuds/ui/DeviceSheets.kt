package com.example.calmbuds.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.bluetooth.CompanionPresenceState
import com.example.calmbuds.bluetooth.OemAutoStartHelper
import com.example.calmbuds.model.AncMode
import com.example.calmbuds.model.AncUiState
import com.example.calmbuds.model.DeviceIconType
import com.example.calmbuds.model.DeviceSortMode
import com.example.calmbuds.model.DeviceUsageStat
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.model.ListeningSession
import com.example.calmbuds.model.PairingUiState
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.model.TrackedDevice
import com.example.calmbuds.model.formatDurationCompact
import com.example.calmbuds.model.formatSharePercent
import com.example.calmbuds.service.AppUpdateUiState
import com.example.calmbuds.service.PopupWallpaperMediaType
import com.example.calmbuds.service.PopupWallpaperStore
import com.example.calmbuds.service.UpdateStatus
import com.example.calmbuds.ui.components.Device3DTurntable
import com.example.calmbuds.ui.components.DeviceArtwork
import com.example.calmbuds.ui.components.DurationHeadline
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassChip
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.AppThemeMode
import com.example.calmbuds.ui.theme.CalmColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun DeviceDetailSheet(
    stat: DeviceUsageStat,
    headset: HeadsetInfo,
    ancState: AncUiState,
    sessions: List<ListeningSession>,
    onSelectAncMode: (AncMode) -> Unit,
    onManageClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val formatter = remember { DateTimeFormatter.ofPattern("yyyy/M/d HH:mm") }
    val zone = remember { ZoneId.systemDefault() }
    val isConnected = headset.isConnected && (
        headset.deviceAddress == stat.device.id ||
            stat.mergedChildren.any { it.id == headset.deviceAddress }
        )

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.66f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                DeviceArtwork(type = stat.device.iconType, size = 62.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stat.device.displayName,
                        color = CalmColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = buildString {
                            append(stat.device.id)
                            if (isConnected) {
                                append(" · 已连接")
                                val l = headset.displayLeftBattery
                                val r = headset.displayRightBattery
                                if (l != null || r != null) {
                                    append(" (L ${l ?: "--"}% · R ${r ?: "--"}%)")
                                }
                            }
                        },
                        color = if (isConnected) CalmColors.SafeGreen else CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                GlassButton(
                    text = "管理",
                    onClick = onManageClick,
                    tone = GlassButtonTone.NEUTRAL,
                    compact = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassCard(modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("累计时长", color = CalmColors.TextSecondary, fontSize = 11.sp)
                        DurationHeadline(stat.totalSec, numberSize = 20.sp, unitSize = 11.sp)
                    }
                }
                GlassCard(modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("时长占比", color = CalmColors.TextSecondary, fontSize = 11.sp)
                        Text(formatSharePercent(stat.sharePercent), color = CalmColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                GlassCard(modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("平均音量", color = CalmColors.TextSecondary, fontSize = 11.sp)
                        Text(
                            text = if (stat.avgVolumeDb > 0f) "${stat.avgVolumeDb.roundToInt()} dB" else "--",
                            color = CalmColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (isConnected && ancState.isSupported) {
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "降噪与通透",
                                color = CalmColors.TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (ancState.isSwitching) "切换中…" else ancState.protocolName,
                                color = if (ancState.isSwitching) CalmColors.AccentBlue else CalmColors.TextMuted,
                                fontSize = 10.5.sp
                            )
                        }
                        val ancModes = AncMode.entries
                        GlassSlidingSegmentedControl(
                            items = ancModes.map { it.label },
                            selectedIndex = ancModes.indexOf(ancState.currentMode).coerceAtLeast(0),
                            onSelectIndex = { idx -> ancModes.getOrNull(idx)?.let(onSelectAncMode) },
                            height = 38.dp,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }

            if (stat.mergedChildren.isNotEmpty()) {
                Text(
                    text = "已合并设备：${stat.mergedChildren.joinToString("、") { it.displayName }}",
                    color = CalmColors.AccentBlue,
                    fontSize = 12.sp
                )
            }

            HorizontalDivider(color = CalmColors.Divider)
            Text("近期佩戴记录（${sessions.size}）", color = CalmColors.TextSecondary, fontSize = 12.sp)

            if (sessions.isEmpty()) {
                Text(
                    text = "暂无佩戴记录。连接耳机后会自动每 5 秒累计一次。",
                    color = CalmColors.TextMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sessions, key = { it.id }) { session ->
                        val startStr = Instant.ofEpochMilli(session.startMs).atZone(zone).format(formatter)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = startStr + if (session.isActive) " · 进行中" else "",
                                    color = if (session.isActive) CalmColors.SafeGreen else CalmColors.TextPrimary,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "平均音量 ${session.avgVolumeDb.roundToInt()} dB(A)",
                                    color = CalmColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                text = formatDurationCompact(session.durationSec),
                                color = CalmColors.AccentBlue,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceManageSheet(
    stat: DeviceUsageStat,
    allRootDevices: List<TrackedDevice>,
    onRename: (String) -> Unit,
    onSelectIcon: (DeviceIconType) -> Unit,
    onMergeInto: (String) -> Unit,
    onUnmergeChild: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember(stat.device.id) { mutableStateOf(stat.device.customName ?: stat.device.bluetoothName) }
    var confirmDelete by remember { mutableStateOf(false) }
    val mergeTargets = allRootDevices.filter { it.id != stat.device.id }

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.72f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("管理设备", color = CalmColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)

            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("自定义显示名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CalmColors.AccentBlue,
                    unfocusedBorderColor = CalmColors.CardBorderTop,
                    focusedTextColor = CalmColors.TextPrimary,
                    unfocusedTextColor = CalmColors.TextPrimary
                )
            )
            GlassButton(
                text = "保存名称",
                onClick = { onRename(nameInput) },
                tone = GlassButtonTone.ACCENT,
                modifier = Modifier.fillMaxWidth()
            )

            Text("设备类型与 3D 模型", color = CalmColors.TextSecondary, fontSize = 12.sp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(136.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CalmColors.AccentSoft.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Device3DTurntable(
                    type = stat.device.iconType,
                    darkSurface = CalmColors.isDark,
                    animateRotation = true,
                    modifier = Modifier
                        .height(126.dp)
                        .fillMaxWidth(0.68f)
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DeviceIconType.entries.forEach { type ->
                    GlassChip(
                        label = type.label,
                        selected = stat.device.iconType == type,
                        onClick = { onSelectIcon(type) },
                        leadingIcon = { DeviceArtwork(type = type, size = 18.dp) }
                    )
                }
            }

            if (stat.mergedChildren.isNotEmpty()) {
                HorizontalDivider(color = CalmColors.Divider)
                Text("已合并到本设备的耳机", color = CalmColors.TextSecondary, fontSize = 12.sp)
                stat.mergedChildren.forEach { child ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(child.displayName, color = CalmColors.TextPrimary, fontSize = 13.sp)
                        TextButton(onClick = { onUnmergeChild(child.id) }) {
                            Text("取消合并", color = CalmColors.AccentBlue)
                        }
                    }
                }
            }

            if (mergeTargets.isNotEmpty()) {
                HorizontalDivider(color = CalmColors.Divider)
                Text("将本设备合并到：", color = CalmColors.TextSecondary, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    mergeTargets.forEach { target ->
                        GlassButton(
                            text = target.displayName,
                            onClick = { onMergeInto(target.id); onDismiss() },
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true
                        )
                    }
                }
            }

            HorizontalDivider(color = CalmColors.Divider)
            if (!confirmDelete) {
                GlassButton(
                    text = "删除该设备及其记录",
                    onClick = { confirmDelete = true },
                    tone = GlassButtonTone.DANGER,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "取消",
                        onClick = { confirmDelete = false },
                        tone = GlassButtonTone.NEUTRAL,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "确认删除",
                        onClick = { onDelete(); onDismiss() },
                        tone = GlassButtonTone.DANGER,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SortAndMergeSheet(
    stats: StatsSnapshot,
    connectedDeviceAddress: String? = null,
    onSelectSortMode: (DeviceSortMode) -> Unit,
    onMoveDevice: (String, Boolean) -> Unit,
    onMergeDevices: (sourceId: String, targetId: String) -> Unit,
    onUnmergeDevice: (sourceId: String) -> Unit,
    onDeleteDevices: (Set<String>) -> Unit = {},
    onDismiss: () -> Unit
) {
    val rootStats = stats.devicesSorted
    val rootDevices = rootStats.map { it.device }
    val allDevices = stats.allDevices
    var tabIndex by remember { mutableIntStateOf(0) } // 0=排序与合并, 1=批量删除
    var selectedSource by remember { mutableStateOf<String?>(null) }
    var selectedTarget by remember { mutableStateOf<String?>(null) }
    var selectedDeleteIds by remember(allDevices) { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.78f
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("管理设备", color = CalmColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    GlassSlidingSegmentedControl(
                        items = listOf("排序与合并", "批量删除"),
                        selectedIndex = tabIndex,
                        onSelectIndex = {
                            tabIndex = it
                            confirmBatchDelete = false
                        },
                        height = 38.dp,
                        fontSize = 13.sp
                    )
                }
            }

            if (tabIndex == 1) {
                item {
                    val allIds = allDevices.map { it.id }.toSet()
                    val allSelected = allIds.isNotEmpty() && selectedDeleteIds.size == allIds.size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已选 ${selectedDeleteIds.size} / ${allDevices.size} 台设备",
                            color = CalmColors.TextSecondary,
                            fontSize = 12.5.sp
                        )
                        if (allDevices.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    confirmBatchDelete = false
                                    selectedDeleteIds = if (allSelected) emptySet() else allIds
                                }
                            ) {
                                Text(
                                    text = if (allSelected) "取消全选" else "全选",
                                    color = CalmColors.AccentBlue,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (allDevices.isEmpty()) {
                    item {
                        Text(
                            text = "暂无可删除的设备记录。",
                            color = CalmColors.TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    }
                } else {
                    val durationById = rootStats.associate { it.device.id to it.totalSec }
                    items(allDevices, key = { "batch_${it.id}" }) { dev ->
                        val checked = dev.id in selectedDeleteIds
                        val isOnline = connectedDeviceAddress != null && dev.id == connectedDeviceAddress
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (checked) CalmColors.DangerRed.copy(alpha = 0.08f)
                                    else CalmColors.PillBg
                                )
                                .border(
                                    width = 0.8.dp,
                                    color = if (checked) CalmColors.DangerRed.copy(alpha = 0.42f) else CalmColors.CardBorderTop,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    confirmBatchDelete = false
                                    selectedDeleteIds = if (checked) {
                                        selectedDeleteIds - dev.id
                                    } else {
                                        selectedDeleteIds + dev.id
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (checked) CalmColors.DangerRed else Color.Transparent)
                                    .border(
                                        width = 1.6.dp,
                                        color = if (checked) CalmColors.DangerRed else CalmColors.TextMuted,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (checked) {
                                    Text("✓", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            DeviceArtwork(type = dev.iconType, size = 32.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dev.displayName,
                                    color = CalmColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                val sub = buildString {
                                    val sec = durationById[dev.id] ?: 0L
                                    if (sec > 0L) append(formatDurationCompact(sec)) else append("暂无佩戴时长")
                                    if (isOnline) append(" · 当前在线")
                                    if (dev.mergedIntoId != null) append(" · 已合并子设备")
                                }
                                Text(
                                    text = sub,
                                    color = if (isOnline) CalmColors.SafeGreen else CalmColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        if (!confirmBatchDelete) {
                            GlassButton(
                                text = if (selectedDeleteIds.isEmpty()) "请先勾选要删除的设备" else "批量删除已选（${selectedDeleteIds.size}）",
                                enabled = selectedDeleteIds.isNotEmpty(),
                                tone = GlassButtonTone.DANGER,
                                onClick = { confirmBatchDelete = true },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "将永久删除所选 ${selectedDeleteIds.size} 台设备及其全部历史佩戴记录，无法恢复。",
                                    color = CalmColors.DangerRed,
                                    fontSize = 12.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    GlassButton(
                                        text = "取消",
                                        tone = GlassButtonTone.NEUTRAL,
                                        onClick = { confirmBatchDelete = false },
                                        modifier = Modifier.weight(1f)
                                    )
                                    GlassButton(
                                        text = "确认删除",
                                        tone = GlassButtonTone.DANGER,
                                        onClick = {
                                            val ids = selectedDeleteIds
                                            onDeleteDevices(ids)
                                            selectedDeleteIds = emptySet()
                                            confirmBatchDelete = false
                                            onDismiss()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
            item {
                Text("设备排序方式", color = CalmColors.TextSecondary, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DeviceSortMode.entries.forEach { mode ->
                        GlassChip(
                            label = mode.label,
                            selected = stats.sortMode == mode,
                            onClick = { onSelectSortMode(mode) }
                        )
                    }
                }
            }

            if (stats.sortMode == DeviceSortMode.CUSTOM && rootDevices.size > 1) {
                item {
                    Text("调整自定义顺序", color = CalmColors.TextSecondary, fontSize = 12.sp)
                }
                items(rootDevices, key = { "sort_${it.id}" }) { dev ->
                    val idx = rootDevices.indexOf(dev)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            DeviceArtwork(type = dev.iconType, size = 28.dp)
                            Text(dev.displayName, color = CalmColors.TextPrimary, fontSize = 14.sp)
                        }
                        Row {
                            TextButton(enabled = idx > 0, onClick = { onMoveDevice(dev.id, true) }) {
                                Text("上移", color = if (idx > 0) CalmColors.AccentBlue else CalmColors.TextMuted)
                            }
                            TextButton(enabled = idx < rootDevices.lastIndex, onClick = { onMoveDevice(dev.id, false) }) {
                                Text("下移", color = if (idx < rootDevices.lastIndex) CalmColors.AccentBlue else CalmColors.TextMuted)
                            }
                        }
                    }
                }
            }

            item {
                HorizontalDivider(color = CalmColors.Divider)
                Text("合并重复或更换后的耳机", color = CalmColors.TextSecondary, fontSize = 12.sp)
                Text(
                    "合并后原始记录仍会保留，随时可以取消合并。",
                    color = CalmColors.TextMuted,
                    fontSize = 11.sp
                )
            }

            if (rootDevices.size >= 2) {
                item {
                    Text("选择要并入的耳机（来源）", color = CalmColors.TextSecondary, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rootDevices.forEach { d ->
                            GlassChip(
                                label = d.displayName,
                                selected = selectedSource == d.id,
                                onClick = { selectedSource = d.id }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("合并到目标耳机", color = CalmColors.TextSecondary, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rootDevices.filter { it.id != selectedSource }.forEach { d ->
                            GlassChip(
                                label = d.displayName,
                                selected = selectedTarget == d.id,
                                onClick = { selectedTarget = d.id }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val canMerge = selectedSource != null && selectedTarget != null && selectedSource != selectedTarget
                    GlassButton(
                        text = "确认合并",
                        enabled = canMerge,
                        tone = GlassButtonTone.ACCENT,
                        onClick = {
                            val src = selectedSource ?: return@GlassButton
                            val tgt = selectedTarget ?: return@GlassButton
                            onMergeDevices(src, tgt)
                            selectedSource = null
                            selectedTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (stats.mergedDevices.isNotEmpty()) {
                item {
                    HorizontalDivider(color = CalmColors.Divider)
                    Text("已合并的设备", color = CalmColors.TextSecondary, fontSize = 12.sp)
                }
                items(stats.mergedDevices, key = { "merged_${it.id}" }) { child ->
                    val targetName = stats.allDevices.firstOrNull { it.id == child.mergedIntoId }?.displayName ?: "未知"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${child.displayName} → $targetName", color = CalmColors.TextPrimary, fontSize = 13.sp)
                        TextButton(onClick = { onUnmergeDevice(child.id) }) {
                            Text("取消合并", color = CalmColors.AccentBlue)
                        }
                    }
                }
            }
            } // end tabIndex == 0
        }
    }
}

@Composable
fun StatsSettingsSheet(
    stats: StatsSnapshot,
    themeMode: AppThemeMode,
    updateState: AppUpdateUiState,
    hasOverlayPermission: Boolean,
    isIgnoringBatteryOpt: Boolean,
    companionState: CompanionPresenceState,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUpdateSheet: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onAssociateCompanion: () -> Unit,
    onOpenAppBackgroundSettings: () -> Unit,
    onToggleConnectPopup: (Boolean) -> Unit,
    onPickPopupWallpaperImage: () -> Unit,
    onPickPopupWallpaperVideo: () -> Unit,
    onClearPopupWallpaper: () -> Unit,
    onPopupWallpaperDimChange: (Float) -> Unit,
    onToggleOnlyWhenPlaying: (Boolean) -> Unit,
    onClearRealRecords: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = CalmColors.palette
    val wallpaperState by PopupWallpaperStore.state.collectAsState()
    val previewBmp = remember(wallpaperState.hasWallpaper, wallpaperState.version) {
        if (wallpaperState.hasWallpaper) PopupWallpaperStore.loadBitmap(context)?.asImageBitmap() else null
    }
    var dimVal by remember(wallpaperState.dimAlpha) { mutableFloatStateOf(wallpaperState.dimAlpha) }
    var confirmClear by remember { mutableStateOf(false) }

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.90f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("设置", color = CalmColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)

            // 1. Theme mode selector (跟随系统 / 明亮 / 深色) — translucent sliding glass pill
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("外观主题", color = CalmColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                val modes = AppThemeMode.entries
                GlassSlidingSegmentedControl(
                    items = modes.map { it.label },
                    selectedIndex = modes.indexOf(themeMode).coerceAtLeast(0),
                    onSelectIndex = { idx -> modes.getOrNull(idx)?.let(onSelectThemeMode) },
                    height = 42.dp,
                    fontSize = 13.sp
                )
            }

            HorizontalDivider(color = CalmColors.Divider)

            // 2. Universal background Bluetooth popup setup
            DarkToggleRow(
                label = "耳机连接时弹出桌面卡片",
                checked = stats.connectPopupEnabled,
                onCheckedChange = onToggleConnectPopup
            )
            if (stats.connectPopupEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("悬浮窗权限（桌面弹窗必需）", color = CalmColors.TextSecondary, fontSize = 12.5.sp)
                    if (hasOverlayPermission) {
                        Text("已开启", color = CalmColors.SafeGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    } else {
                        GlassButton(
                            text = "去开启",
                            onClick = onRequestOverlayPermission,
                            tone = GlassButtonTone.ACCENT,
                            compact = true
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("后台无限制（防系统杀进程）", color = CalmColors.TextSecondary, fontSize = 12.5.sp)
                    if (isIgnoringBatteryOpt) {
                        Text("已开启", color = CalmColors.SafeGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    } else {
                        GlassButton(
                            text = "去开启",
                            onClick = onRequestIgnoreBatteryOpt,
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true
                        )
                    }
                }
                if (companionState.isSupported) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("系统级开盒唤醒（不进软件弹窗）", color = CalmColors.TextSecondary, fontSize = 12.5.sp)
                            if (companionState.associatedAddresses.isNotEmpty()) {
                                Text(
                                    text = "已绑定 ${companionState.associatedAddresses.size} 台耳机",
                                    color = CalmColors.SafeGreen,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        GlassButton(
                            text = if (companionState.associatedAddresses.isNotEmpty()) "添加耳机" else "去绑定",
                            onClick = onAssociateCompanion,
                            tone = if (companionState.associatedAddresses.isEmpty()) GlassButtonTone.ACCENT else GlassButtonTone.NEUTRAL,
                            compact = true
                        )
                    }
                }
                Text(
                    text = OemAutoStartHelper.getBrandGuidance(),
                    color = CalmColors.TextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                Text(
                    text = "一键前往本机「自启动 / 后台弹出界面」设置 →",
                    color = CalmColors.AccentBlue,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenAppBackgroundSettings)
                        .padding(vertical = 2.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("弹窗壁纸（支持图片或 ≤8 秒视频）", color = CalmColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(palette.cardTop, palette.cardBottom)
                            )
                        )
                        .border(1.dp, palette.cardBorderTop, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (previewBmp != null) {
                        Image(
                            bitmap = previewBmp,
                            contentDescription = "自定义弹窗壁纸预览",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(Color(0xFF141210).copy(alpha = dimVal))
                        )
                    }
                    val badgeLabel = when {
                        wallpaperState.mediaType == PopupWallpaperMediaType.VIDEO -> {
                            val secText = String.format("%.1f", wallpaperState.videoDurationMs / 1000f)
                            "动态视频壁纸 · ${secText}秒静音循环"
                        }
                        wallpaperState.mediaType == PopupWallpaperMediaType.IMAGE -> "已设置图片壁纸"
                        else -> "跟随当前主题样式"
                    }
                    Text(
                        text = badgeLabel,
                        color = if (wallpaperState.hasWallpaper) Color(0xFFF5F2EC) else palette.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassButton(
                        text = "选择图片",
                        onClick = onPickPopupWallpaperImage,
                        tone = GlassButtonTone.NEUTRAL,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "选择视频 (≤8s)",
                        onClick = onPickPopupWallpaperVideo,
                        tone = GlassButtonTone.NEUTRAL,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (wallpaperState.hasWallpaper) {
                    GlassButton(
                        text = "恢复默认样式",
                        onClick = onClearPopupWallpaper,
                        tone = GlassButtonTone.NEUTRAL,
                        compact = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "视频将自动静音并截取前 8 秒循环播放，自适应弹窗尺寸不拉伸。",
                    color = CalmColors.TextMuted,
                    fontSize = 11.5.sp
                )

                if (wallpaperState.hasWallpaper) {
                    Text(
                        text = "壁纸遮罩暗度：${(dimVal * 100).roundToInt()}%",
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Slider(
                        value = dimVal,
                        onValueChange = { dimVal = it },
                        onValueChangeFinished = { onPopupWallpaperDimChange(dimVal) },
                        valueRange = 0.15f..0.78f,
                        colors = SliderDefaults.colors(
                            thumbColor = CalmColors.AccentBlue,
                            activeTrackColor = CalmColors.AccentBlue,
                            inactiveTrackColor = CalmColors.BarTrack
                        )
                    )
                }
            }

            HorizontalDivider(color = CalmColors.Divider)

            // Software version & in-app update section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "软件版本与在线更新（v${updateState.currentVersionName}）",
                        color = CalmColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = updateState.message.ifBlank { "支持在软件内直接下载并覆盖更新" },
                        color = when (updateState.status) {
                            UpdateStatus.AVAILABLE, UpdateStatus.READY_TO_INSTALL -> CalmColors.AccentBlue
                            UpdateStatus.UP_TO_DATE -> CalmColors.SafeGreen
                            UpdateStatus.ERROR -> CalmColors.DangerRed
                            else -> CalmColors.TextMuted
                        },
                        fontSize = 11.5.sp
                    )
                }
                val isActionable = updateState.status == UpdateStatus.AVAILABLE ||
                    updateState.status == UpdateStatus.DOWNLOADING ||
                    updateState.status == UpdateStatus.READY_TO_INSTALL
                GlassButton(
                    text = when (updateState.status) {
                        UpdateStatus.CHECKING -> "检查中…"
                        UpdateStatus.DOWNLOADING -> "下载 ${(updateState.progress * 100).toInt()}%"
                        UpdateStatus.READY_TO_INSTALL -> "立即安装"
                        UpdateStatus.AVAILABLE -> "立即更新"
                        else -> "检查更新"
                    },
                    onClick = {
                        if (isActionable) onOpenUpdateSheet() else onCheckUpdate()
                    },
                    tone = if (isActionable) GlassButtonTone.ACCENT else GlassButtonTone.NEUTRAL,
                    compact = true
                )
            }

            HorizontalDivider(color = CalmColors.Divider)

            // 3. Stats & data
            DarkToggleRow(
                label = "仅播放音频时计入佩戴时长",
                checked = stats.countOnlyWhenPlaying,
                onCheckedChange = onToggleOnlyWhenPlaying
            )

            if (!confirmClear) {
                GlassButton(
                    text = "清空统计记录",
                    onClick = { confirmClear = true },
                    tone = GlassButtonTone.DANGER,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "取消",
                        onClick = { confirmClear = false },
                        tone = GlassButtonTone.NEUTRAL,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "确认清空",
                        onClick = {
                            onClearRealRecords()
                            confirmClear = false
                        },
                        tone = GlassButtonTone.DANGER,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun PairingBottomSheet(
    pairing: PairingUiState,
    connectedAddress: String?,
    onScan: () -> Unit,
    onStopScan: () -> Unit,
    onPair: (String) -> Unit,
    onToggleShowAll: (Boolean) -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    RubberBandBottomSheet(
        onDismiss = {
            onStopScan()
            onDismiss()
        },
        initialFraction = 0.72f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 36.dp)
        ) {
            PairingCard(
                pairing = pairing,
                connectedAddress = connectedAddress,
                onScan = onScan,
                onStopScan = onStopScan,
                onPair = onPair,
                onToggleShowAll = onToggleShowAll,
                onOpenBluetoothSettings = onOpenBluetoothSettings
            )
        }
    }
}
