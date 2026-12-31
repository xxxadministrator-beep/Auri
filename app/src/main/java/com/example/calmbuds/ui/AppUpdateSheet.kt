package com.example.calmbuds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.service.AppUpdateUiState
import com.example.calmbuds.service.UpdateStatus
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors

/**
 * Clean iOS 26 Liquid Glass in-app update sheet allowing users to download and overwrite-install
 * new versions directly inside Auri without opening a browser or uninstalling old data.
 */
@Composable
fun AppUpdateSheet(
    state: AppUpdateUiState,
    onCheckUpdate: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallNow: () -> Unit,
    onDismiss: () -> Unit
) {
    fun formatMb(bytes: Long): String = if (bytes <= 0L) "--" else "%.1f MB".format(bytes / (1024f * 1024f))

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.62f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = when (state.status) {
                            UpdateStatus.AVAILABLE -> "发现新版本"
                            UpdateStatus.DOWNLOADING -> "正在下载更新"
                            UpdateStatus.READY_TO_INSTALL -> "准备安装更新"
                            UpdateStatus.UP_TO_DATE -> "已是最新版本"
                            UpdateStatus.CHECKING -> "正在检查更新"
                            else -> "软件更新"
                        },
                        color = CalmColors.TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val versionLine = if (state.latestVersion.isNotBlank() && state.status != UpdateStatus.UP_TO_DATE) {
                        "v${state.currentVersionName}  →  v${state.latestVersion}"
                    } else {
                        "当前版本 v${state.currentVersionName}"
                    }
                    Text(
                        text = versionLine,
                        color = CalmColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (state.sourceLabel.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CalmColors.AccentSoft)
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = state.sourceLabel,
                            color = CalmColors.AccentBlue,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (state.releaseNotes.isNotBlank()) {
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.releaseTitle.ifBlank { "更新说明" },
                            color = CalmColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = state.releaseNotes,
                            color = CalmColors.TextSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            if (state.status == UpdateStatus.DOWNLOADING) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(50)),
                        color = CalmColors.AccentBlue,
                        trackColor = CalmColors.BarTrack
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${(state.progress * 100).toInt()}%",
                            color = CalmColors.AccentBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${formatMb(state.downloadedBytes)} / ${formatMb(state.totalBytes)}",
                            color = CalmColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (state.message.isNotBlank() && state.status != UpdateStatus.AVAILABLE) {
                Text(
                    text = state.message,
                    color = if (state.status == UpdateStatus.ERROR) CalmColors.DangerRed else CalmColors.TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )
            }

            Text(
                text = "同签名版本可直接覆盖更新，保留所有佩戴统计、闹钟与壁纸数据（旧版 v2.1.1-release 因签名不同需先卸载一次）。",
                color = CalmColors.TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (state.status) {
                    UpdateStatus.DOWNLOADING -> {
                        GlassButton(
                            text = "取消下载",
                            onClick = onCancelDownload,
                            tone = GlassButtonTone.NEUTRAL,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    UpdateStatus.READY_TO_INSTALL -> {
                        GlassButton(
                            text = "稍后再说",
                            onClick = onDismiss,
                            tone = GlassButtonTone.NEUTRAL,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "立即覆盖安装",
                            onClick = onInstallNow,
                            tone = GlassButtonTone.ACCENT,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                    UpdateStatus.AVAILABLE -> {
                        GlassButton(
                            text = "稍后再说",
                            onClick = onDismiss,
                            tone = GlassButtonTone.NEUTRAL,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "立即下载并更新",
                            onClick = onStartDownload,
                            tone = GlassButtonTone.ACCENT,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                    UpdateStatus.ERROR -> {
                        GlassButton(
                            text = "关闭",
                            onClick = onDismiss,
                            tone = GlassButtonTone.NEUTRAL,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = if (state.apkDownloadUrl.isNotBlank()) "重试下载" else "重新检查",
                            onClick = {
                                if (state.apkDownloadUrl.isNotBlank()) onStartDownload() else onCheckUpdate()
                            },
                            tone = GlassButtonTone.ACCENT,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                    else -> {
                        GlassButton(
                            text = "重新检查",
                            onClick = onCheckUpdate,
                            tone = GlassButtonTone.NEUTRAL,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "知道了",
                            onClick = onDismiss,
                            tone = GlassButtonTone.ACCENT,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
