package com.kacpify.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.update.AppUpdateRelease
import com.kacpify.app.data.update.UpdateDownloadState
import com.kacpify.app.ui.glass.LiquidGlassDialog
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary

@Composable
fun AppUpdateDialog(
    currentVersion: String,
    release: AppUpdateRelease,
    downloadState: UpdateDownloadState,
    needsInstallPermission: Boolean,
    onStartDownload: () -> Unit,
    onInstallReadyApk: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onUninstallOldVersion: () -> Unit = {},
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = LocalKacpifyAccent.current
    val isDownloading = downloadState is UpdateDownloadState.Downloading

    LiquidGlassDialog(
        onDismiss = { if (!isDownloading) onDismiss() }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Update available",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = SpotifyTextPrimary
                    )
                    Text(
                        text = "v$currentVersion -> v${release.versionName}" +
                            if (release.apkSizeBytes > 0L) " • ${formatMb(release.apkSizeBytes)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (release.changelog.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = release.changelog,
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                        color = Color.White.copy(alpha = 0.82f)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            when (downloadState) {
                is UpdateDownloadState.Downloading -> {
                    val pct = (downloadState.progress * 100f).toInt().coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Downloading update...",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SpotifyTextPrimary
                        )
                        Text(
                            text = if (downloadState.totalBytes > 0L) {
                                "${formatMb(downloadState.downloadedBytes)} / ${formatMb(downloadState.totalBytes)} ($pct%)"
                            } else {
                                formatMb(downloadState.downloadedBytes)
                            },
                            fontSize = 12.sp,
                            color = SpotifyTextSecondary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { downloadState.progress.coerceIn(0.02f, 1f) },
                        color = accent,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }

                is UpdateDownloadState.ReadyToInstall -> {
                    if (!downloadState.signatureCompatible) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SpotifyError.copy(alpha = 0.14f))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "One-time signing upgrade for Kacpify 2.0: uninstall the older debug-signed build once, then install v${release.versionName}. Every update after this installs in-place automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 18.sp,
                                color = Color.White.copy(alpha = 0.90f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(SpotifyError)
                                .spotifyBounceClick(scaleDown = 0.97f, onClick = onUninstallOldVersion)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Uninstall Old Build",
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (needsInstallPermission) {
                        Text(
                            text = "Allow \"Install unknown apps\" for Kacpify once, then return here to finish installing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(accent)
                                .spotifyBounceClick(scaleDown = 0.97f, onClick = onOpenInstallPermission)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Allow Installs & Continue",
                                fontWeight = FontWeight.Bold,
                                color = SpotifyPureBlack
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(accent)
                                .spotifyBounceClick(scaleDown = 0.97f, onClick = onInstallReadyApk)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Install Kacpify v${release.versionName}",
                                fontWeight = FontWeight.Bold,
                                color = SpotifyPureBlack
                            )
                        }
                    }
                }

                is UpdateDownloadState.Error -> {
                    Text(
                        text = downloadState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyError
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent)
                            .spotifyBounceClick(scaleDown = 0.97f, onClick = onStartDownload)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Retry Download",
                            fontWeight = FontWeight.Bold,
                            color = SpotifyPureBlack
                        )
                    }
                }

                UpdateDownloadState.Idle -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent)
                            .spotifyBounceClick(scaleDown = 0.97f, onClick = onStartDownload)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Download & Install",
                            fontWeight = FontWeight.Bold,
                            color = SpotifyPureBlack
                        )
                    }
                }
            }

            if (!isDownloading) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onSkipVersion) {
                        Text("Skip v${release.versionName}", color = SpotifyTextSecondary, fontSize = 12.5.sp)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Later", color = SpotifyTextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    return "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
