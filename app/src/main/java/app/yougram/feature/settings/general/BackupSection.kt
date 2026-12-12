package app.yougram.feature.settings.general

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.yougram.core.cloud.LocalYougramCloud
import app.yougram.core.settings.SettingsBackup
import app.yougram.feature.settings.component.ExpressiveSectionHeader
import app.yougram.feature.settings.component.SettingGroup
import app.yougram.feature.settings.component.SettingRow
import kotlinx.coroutines.launch

/** «Резервная копия»: в файл / из файла и на сервер Yougram Cloud / с сервера. */
@Composable
fun BackupSection() {
    val context = LocalContext.current
    val cloud = LocalYougramCloud.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun launchTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { toast("Ошибка: ${e.message}") } finally { busy = false }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) launchTask {
            context.contentResolver.openOutputStream(uri)!!.use { SettingsBackup.export(context, it) }
            toast("Настройки сохранены")
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) launchTask {
            context.contentResolver.openInputStream(uri)!!.use { SettingsBackup.import(context, it) }.getOrThrow()
            SettingsBackup.restart(context)
        }
    }

    ExpressiveSectionHeader("Резервная копия настроек")
    SettingGroup {
        item {
            SettingRow("Сохранить в файл", icon = Icons.Filled.FileDownload,
                onClick = { exportLauncher.launch("yougram-settings.zip") })
        }
        item {
            SettingRow("Загрузить из файла", icon = Icons.Filled.FileUpload,
                subtitle = "Текущие настройки заменятся, приложение перезапустится",
                onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream")) })
        }
        if (cloud != null) {
            item {
                SettingRow("Сохранить на сервер", icon = Icons.Filled.CloudUpload,
                    subtitle = if (busy) "Подождите…" else "Копия привязана к этому аккаунту Telegram",
                    onClick = { launchTask { cloud.uploadSettings(); toast("Копия сохранена на сервере") } })
            }
            item {
                SettingRow("Восстановить с сервера", icon = Icons.Filled.CloudDownload,
                    onClick = { launchTask { cloud.restoreSettings().getOrThrow(); SettingsBackup.restart(context) } })
            }
        }
    }
}
