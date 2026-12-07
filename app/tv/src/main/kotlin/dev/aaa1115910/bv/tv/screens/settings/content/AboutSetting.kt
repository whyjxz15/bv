package dev.aaa1115910.bv.tv.screens.settings.content

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.aaa1115910.bv.BuildConfig
import dev.aaa1115910.bv.R
import dev.aaa1115910.bv.network.GithubApi
import dev.aaa1115910.bv.tv.component.settings.UpdateDialog
import dev.aaa1115910.bv.tv.screens.settings.SettingsMenuNavItem
import dev.aaa1115910.bv.ui.theme.BVTheme
import dev.aaa1115910.bv.util.fException
import dev.aaa1115910.bv.util.fInfo
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun AboutSetting(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val logger = KotlinLogging.logger("AboutSetting")

    var showUpdateDialog by remember { mutableStateOf(false) }
    var latestVersionName by remember { mutableStateOf("Loading...") }

    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            runCatching {
                latestVersionName = GithubApi.getLatestBuild().name
                if (latestVersionName.isEmpty()) {
                    latestVersionName = GithubApi.getLatestBuild().tagName
                }

                logger.fInfo { "Find latest version $latestVersionName" }
            }.onFailure {
                logger.fException(it) { "Failed to get latest version" }
                latestVersionName = "Error"
            }
        }
    }

    Box(
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = SettingsMenuNavItem.About.getDisplayName(context),
                style = MaterialTheme.typography.displaySmall
            )
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.about_statement),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.Red
                )
                Text(
                    text = stringResource(
                        R.string.settings_version_current_version,
                        "${BuildConfig.VERSION_NAME}.${BuildConfig.BUILD_TYPE}"
                    )
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.settings_version_latest_version,
                            latestVersionName
                        )
                    )
                }
            }
            Button(onClick = { showUpdateDialog = true }) {
                Text(text = stringResource(R.string.settings_version_check_update_button))
            }
            // 问题反馈 / 上游QQ交流群（blbl 设置页同款，待定 19①）
            val issuesUrl = stringResource(R.string.about_issues_url)
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(issuesUrl)))
                    }
                }
            ) {
                Text(text = stringResource(R.string.about_issues))
            }
            val qqGroup = stringResource(R.string.about_qq_group_number)
            Button(
                onClick = {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("QQ群", qqGroup))
                    Toast.makeText(
                        context,
                        context.getString(R.string.about_qq_group_toast, qqGroup),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            ) {
                Text(text = stringResource(R.string.about_qq_group))
            }
            Text(
                text = stringResource(R.string.about_qq_group_desc),
                style = MaterialTheme.typography.labelMedium
            )
        }
        Column(
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Text(
                text = "https://github.com/fantasytyx/bv"
            )
            Text(
                text = "forked from aaa1115910/bv",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }

    UpdateDialog(
        show = showUpdateDialog,
        onHideDialog = { showUpdateDialog = false }
    )
}

@Preview(device = "id:tv_1080p")
@Composable
private fun AboutSettingPreview() {
    BVTheme {
        AboutSetting()
    }
}