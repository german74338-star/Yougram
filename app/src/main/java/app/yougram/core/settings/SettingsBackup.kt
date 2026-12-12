package app.yougram.core.settings

import android.content.Context
import android.content.Intent
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Резервная копия настроек клиента: SharedPreferences + файлы оформления в одном .zip.
 * Аккаунты, токены, PIN/блокировка и данные TDLib сюда намеренно не попадают.
 */
object SettingsBackup {
    private const val FORMAT = 1
    private const val MANIFEST = "manifest.json"
    private const val FILES_TOKEN = "\${FILES}"

    /**
     * Какие prefs-файлы переносим. Никогда не добавлять: yougram_accounts, yougram_auth_tokens, yougram_lock, yougram_cloud.
     * Сервер без авторизации отдаёт копию любому, кто знает id, поэтому личное (yougram_message_notes,
     * yougram_hidden_chats, yougram_auto_reply) сюда тоже не входит — только оформление и поведение клиента.
     */
    private val PREFS = listOf(
        "yougram_settings", "yougram_plates", "yougram_themes", "yougram_wallpaper",
        "yougram_chat_plates", "yougram_i18n", "custom_app_icon", "yougram_plugins",
    )

    /** Файлы и папки внутри filesDir. */
    private val FILES = listOf(
        "profile_banner.jpg", "wallpaper_photo.jpg", "chat_wallpaper.jpg", "custom_app_icon.jpg",
        "fonts", "google_fonts", "chat_plates", "i18n",
    )

    suspend fun export(context: Context, out: OutputStream) = withContext(Dispatchers.IO) {
        val root = context.filesDir
        ZipOutputStream(out).use { zip ->
            val prefsJson = JSONObject()
            for (name in PREFS) {
                val all = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
                if (all.isEmpty()) continue
                val obj = JSONObject()
                for ((k, v) in all) obj.put(k, typed(v, root.absolutePath) ?: continue)
                prefsJson.put(name, obj)
            }
            val manifest = JSONObject()
                .put("format", FORMAT)
                .put("app", app.yougram.BuildConfig.VERSION_NAME)
                .put("created", System.currentTimeMillis())
                .put("prefs", prefsJson)
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest.toString().toByteArray())
            zip.closeEntry()

            for (name in FILES) {
                val f = File(root, name)
                if (!f.exists()) continue
                f.walkTopDown().filter { it.isFile }.forEach { file ->
                    zip.putNextEntry(ZipEntry("files/" + file.relativeTo(root).invariantSeparatorsPath))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Восстанавливает копию. После успеха нужно перезапустить приложение ([restart]). */
    suspend fun import(context: Context, input: InputStream): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = context.filesDir.canonicalFile
            var manifest: JSONObject? = null
            val staged = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }

            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    when {
                        e.name == MANIFEST -> manifest = JSONObject(zip.readBytes().decodeToString())
                        e.name.startsWith("files/") && !e.isDirectory -> {
                            val rel = e.name.removePrefix("files/")
                            require(FILES.any { rel == it || rel.startsWith("$it/") }) { "Лишний файл: $rel" }
                            val target = File(staged, rel).canonicalFile
                            require(target.path.startsWith(staged.canonicalPath + File.separator)) { "Zip slip" }
                            target.parentFile?.mkdirs()
                            target.outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            }
            val m = requireNotNull(manifest) { "Это не резервная копия Yougram" }
            require(m.optInt("format") <= FORMAT) { "Копия сделана более новой версией приложения" }

            // Файлы: сначала всё распаковали во временную папку, только потом заменяем.
            for (name in FILES) {
                val src = File(staged, name)
                if (!src.exists()) continue
                val dst = File(root, name)
                dst.deleteRecursively()
                src.copyRecursively(dst, overwrite = true)
            }
            staged.deleteRecursively()

            val prefs = m.optJSONObject("prefs") ?: JSONObject()
            for (name in PREFS) {
                val obj = prefs.optJSONObject(name) ?: continue
                val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
                for (key in obj.keys()) {
                    val t = obj.getJSONObject(key)
                    when (t.getString("t")) {
                        "b" -> edit.putBoolean(key, t.getBoolean("v"))
                        "i" -> edit.putInt(key, t.getInt("v"))
                        "l" -> edit.putLong(key, t.getLong("v"))
                        "f" -> edit.putFloat(key, t.getDouble("v").toFloat())
                        "s" -> edit.putString(key, t.getString("v").replace(FILES_TOKEN, root.absolutePath))
                        "ss" -> {
                            val arr = t.getJSONArray("v")
                            edit.putStringSet(key, (0 until arr.length()).map { arr.getString(it) }.toSet())
                        }
                    }
                }
                edit.commit() // синхронно: дальше перезапуск процесса
            }
        }
    }

    /** Перезапуск: репозитории держат настройки в StateFlow и перечитают их только при старте. */
    fun restart(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    private fun typed(v: Any?, filesPath: String): JSONObject? = when (v) {
        is Boolean -> JSONObject().put("t", "b").put("v", v)
        is Int -> JSONObject().put("t", "i").put("v", v)
        is Long -> JSONObject().put("t", "l").put("v", v)
        is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
        // Абсолютные пути (например, к своему шрифту) переносимы между устройствами только через подстановку.
        is String -> JSONObject().put("t", "s").put("v", v.replace(filesPath, FILES_TOKEN))
        is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.filterIsInstance<String>()))
        else -> null
    }
}
