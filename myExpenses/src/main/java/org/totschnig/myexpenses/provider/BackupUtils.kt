package org.totschnig.myexpenses.provider

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.util.Xml
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.preference.DecryptionException
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.sync.SyncAdapter
import org.totschnig.myexpenses.util.AppDirHelper
import org.totschnig.myexpenses.util.ZipUtils
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.localizedThrowable
import timber.log.Timber

const val BACKUP_DB_FILE_NAME = "BACKUP"
const val BACKUP_PREF_FILE_NAME = "BACKUP_PREF"
const val BACKUP_DATASTORE_FILE_NAME = "ui_settings.preferences_pb"

@Synchronized
fun doBackup(
    context: Context,
    prefHandler: PrefHandler,
    syncBackend: String?,
    lenientMode: Boolean = false
): Result<Pair<DocumentFile, List<DocumentFile>>> = AppDirHelper.checkAppDir(
    context
).mapCatching { appDir ->
    val password = try {
        val legacyPassword = prefHandler.getString(PrefKey.EXPORT_PASSWORD, null)
        context.injector.securePreferenceDataStore()
            .getString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), legacyPassword)
    } catch (_: DecryptionException) {
        throw localizedThrowable(context, R.string.backup_error_passphrase_decryption)
    }
    val encrypted = !TextUtils.isEmpty(password)
    val backupFile =
        requireBackupFile(appDir, prefHandler.backupFilePrefix, encrypted)
            ?: throw localizedThrowable(context, R.string.io_error_backupdir_null)
    val cacheDir = AppDirHelper.newWorkingDirectory(context, "backup").getOrThrow()
    backup(cacheDir, context, prefHandler, lenientMode).getOrThrow()
    try {
        ZipUtils.zipBackup(context, cacheDir, backupFile, password, lenientMode)
        syncBackend?.let {
            try {
                sync(context.contentResolver, it, backupFile)
            } catch (e: Exception) {
                if (!lenientMode) throw e
            }
        }
        backupFile to listOldBackups(appDir, prefHandler)
    } catch (e: Throwable) {
        CrashHandler.report(e)
        throw if (e is OutOfMemoryError && encrypted) {
            Exception(
                "Encrypting large backup file has failed. Unencrypted backups should work."
            )
        } else {
            e
        }
    } finally {
        cacheDir.deleteRecursively()
    }
}

private val PrefHandler.backupFilePrefix
    get() = requireString(
        PrefKey.BACKUP_FILE_PREFIX,
        "myexpenses-backup"
    )

fun listOldBackups(appDir: DocumentFile, prefHandler: PrefHandler): List<DocumentFile> {
    val keep = prefHandler.getInt(PrefKey.PURGE_BACKUP_KEEP, 0)
    return if (prefHandler.getBoolean(PrefKey.PURGE_BACKUP, false) && keep > 0) {
        appDir.listFiles()
            .filter {
                it.name?.matches(
                    """${prefHandler.backupFilePrefix}-\d\d\d\d\d\d\d\d-\d\d\d\d\d\d\..+"""
                        .toRegex()
                ) ==
                    true
            }
            .map { it to it.lastModified() }
            .sortedBy { it.second }
            .dropLast(keep)
            .map { it.first }
    } else {
        emptyList()
    }
}

private fun sync(contentResolver: ContentResolver, backend: String, backupFile: DocumentFile) {
    var backupFileName = backupFile.name
    if (backupFileName == null) {
        CrashHandler.report(Exception("Could not get name from uri ${backupFile.uri}"))
        backupFileName = "backup-" + SimpleDateFormat("yyyMMdd", Locale.US)
            .format(Date())
    }
    DbUtils.storeSetting(
        contentResolver,
        SyncAdapter.KEY_UPLOAD_AUTO_BACKUP_NAME,
        backupFileName
    )
    DbUtils.storeSetting(
        contentResolver,
        SyncAdapter.KEY_UPLOAD_AUTO_BACKUP_URI,
        backupFile.uri.toString()
    )
    DbUtils.storeSetting(
        contentResolver,
        SyncAdapter.KEY_UPLOAD_AUTO_BACKUP_TARGET_ACCOUNT,
        backend
    )
    GenericAccountService.requestSync(
        backend,
        extras = Bundle().apply {
            putBoolean(SyncAdapter.KEY_AUTO_BACKUP_ONLY, true)
        }
    )
}

private fun requireBackupFile(
    appDir: DocumentFile,
    prefix: String,
    encrypted: Boolean
): DocumentFile? = AppDirHelper.timeStampedFile(
    parentDir = appDir,
    prefix = prefix,
    mimeType = if (encrypted) "application/octet-stream" else "application/zip",
    extension = if (encrypted) "enc" else "zip"
)

fun getBackupDbFile(backupDir: File?) = File(backupDir, BACKUP_DB_FILE_NAME)

fun getBackupPrefFile(backupDir: File?) = File(backupDir, BACKUP_PREF_FILE_NAME)

fun getBackupDataStoreFile(backupDir: File?) = File(backupDir, BACKUP_DATASTORE_FILE_NAME)

/**
 * Serializes an in-memory snapshot of [android.content.SharedPreferences.getAll] into Android's
 * standard SharedPreferences XML (`<map>`) format so backups never race with
 * `SharedPreferencesImpl.writeToFile()` renaming or rewriting the live file on disk.
 */
fun writePreferencesToXml(preferences: Map<String, *>, outputFile: File) {
    outputFile.outputStream().buffered().use { out ->
        val serializer = Xml.newSerializer()
        serializer.setOutput(out, Charsets.UTF_8.name())
        serializer.startDocument(Charsets.UTF_8.name(), true)
        serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true)
        serializer.startTag(null, "map")
        for ((key, value) in preferences) {
            when (value) {
                null -> continue

                is String -> {
                    serializer.startTag(null, "string")
                    serializer.attribute(null, "name", key)
                    serializer.text(value)
                    serializer.endTag(null, "string")
                }

                is Int, is Long, is Float, is Boolean -> {
                    val tag = when (value) {
                        is Int -> "int"
                        is Long -> "long"
                        is Float -> "float"
                        else -> "boolean"
                    }
                    serializer.startTag(null, tag)
                    serializer.attribute(null, "name", key)
                    serializer.attribute(null, "value", value.toString())
                    serializer.endTag(null, tag)
                }

                is Set<*> -> {
                    serializer.startTag(null, "set")
                    serializer.attribute(null, "name", key)
                    value.filterIsInstance<String>().forEach { item ->
                        serializer.startTag(null, "string")
                        serializer.text(item)
                        serializer.endTag(null, "string")
                    }
                    serializer.endTag(null, "set")
                }

                else -> Timber.w(
                    "Skipping unsupported preference type %s for key %s",
                    value.javaClass.name,
                    key
                )
            }
        }
        serializer.endTag(null, "map")
        serializer.endDocument()
    }
}
