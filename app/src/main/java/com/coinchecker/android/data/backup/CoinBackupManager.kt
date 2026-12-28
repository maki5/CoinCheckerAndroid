package com.coinchecker.android.data.backup

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.room.withTransaction
import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.LanguageSettingsRepository
import com.coinchecker.android.data.language.SharedPreferencesLanguageSettingsRepository
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.ImageFeatureEntity
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import com.coinchecker.android.data.matching.MatchingSettings
import com.coinchecker.android.data.matching.MatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettingsRepositoryProvider
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorage
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface BackupOperations {
    suspend fun exportBackup(uri: String)

    suspend fun inspectRestore(uri: String): BackupInspection

    suspend fun restoreBackup(
        uri: String,
        mode: RestoreMode,
        expectedArchiveChecksum: String? = null,
    ): BackupSummary
}

/**
 * Creates and restores user-selected backup archives without adding storage permissions.
 *
 * Restores write new photo files first. Room is changed in one transaction only after all
 * archive entries have passed validation, so a failed restore leaves the old collection intact.
 */
class CoinBackupManager(
    context: Context,
    private val database: CoinDatabase = CoinDatabase.getInstance(context),
    private val storage: CoinImageStorage = AndroidCoinImageStorage(context),
    private val languageRepository: LanguageSettingsRepository =
        SharedPreferencesLanguageSettingsRepository(context),
    private val matchingSettingsRepository: MatchingSettingsRepository =
        MatchingSettingsRepositoryProvider.getInstance(context),
) : BackupOperations {
    private val appContext = context.applicationContext

    override suspend fun exportBackup(uri: String) = withContext(Dispatchers.IO) {
        try {
            val snapshot = createSnapshot()
            val temporaryExport = File.createTempFile(
                "coin_export_",
                ".zip",
                appContext.cacheDir,
            )
            try {
                FileOutputStream(temporaryExport).use { rawOutput ->
                    ZipOutputStream(BufferedOutputStream(rawOutput)).use { zip ->
                        zip.putNextEntry(ZipEntry(COIN_BACKUP_MANIFEST_ENTRY))
                        BackupArchiveCodec.write(snapshot, zip)
                        zip.closeEntry()
                        snapshot.files.forEachIndexed { index, file ->
                            val source = storage.fileFor(file.originalName)
                            if (!source.isFile) {
                                throw BackupException("A saved photo is missing; export was stopped")
                            }
                            zip.putNextEntry(ZipEntry(COIN_BACKUP_IMAGE_ENTRY_PREFIX + index))
                            source.inputStream().use { input ->
                                copyAndVerify(input, zip, file)
                            }
                            zip.closeEntry()
                        }
                    }
                }
                val destination = appContext.contentResolver.openOutputStream(Uri.parse(uri), "w")
                    ?: throw BackupException("The selected backup destination could not be opened")
                destination.use { rawOutput ->
                    temporaryExport.inputStream().use { input -> input.copyTo(rawOutput) }
                }
            } finally {
                temporaryExport.delete()
            }
            Unit
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: BackupException) {
            throw exception
        } catch (exception: Exception) {
            throw BackupException("The backup could not be exported", exception)
        }
    }

    override suspend fun inspectRestore(uri: String): BackupInspection =
        withPreparedBackup(Uri.parse(uri)) { prepared ->
            BackupInspection(
                summary = prepared.snapshot.summary,
                existingCoinCount = database.backupDao().findCoins().size,
                archiveChecksum = prepared.checksum,
                hasExistingData = hasExistingData(),
            )
        }

    override suspend fun restoreBackup(
        uri: String,
        mode: RestoreMode,
        expectedArchiveChecksum: String?,
    ): BackupSummary = restoreMutex.withLock {
        withPreparedBackup(
            uri = Uri.parse(uri),
            expectedArchiveChecksum = expectedArchiveChecksum,
        ) { prepared ->
            restorePrepared(prepared, mode)
        }
    }

    private suspend fun createSnapshot(): CoinBackupSnapshot {
        val contents = database.withTransaction {
            DatabaseContents(
                coins = database.backupDao().findCoins(),
                images = database.backupDao().findAllImages(),
                matchEdges = database.backupDao().findAllMatchEdges(),
                features = database.backupDao().findAllFeatures(),
                sequences = readSequences(),
            )
        }
        val fileNames = contents.images.map { it.fileName }.distinct()
        val files = fileNames.map { fileName ->
            val file = storage.fileFor(fileName)
            if (!file.isFile) {
                throw BackupException("A saved photo is missing; a complete backup cannot be created")
            }
            val size = file.length()
            if (size <= 0L || size > MAX_IMAGE_BYTES) {
                throw BackupException("A saved photo has an unsupported size")
            }
            BackupFile(
                originalName = fileName,
                sizeBytes = size,
                checksum = sha256(file),
            )
        }
        if (files.sumOf { it.sizeBytes } > MAX_TOTAL_IMAGE_BYTES) {
            throw BackupException("The collection is too large for one backup archive")
        }
        val fileIndices = files.mapIndexed { index, file -> file.originalName to index }.toMap()
        return CoinBackupSnapshot(
            createdAt = System.currentTimeMillis(),
            languageTag = languageRepository.getLanguage().languageTag,
            similarityThresholdPercent = matchingSettingsRepository.getSettings()
                .similarityThresholdPercent,
            coins = contents.coins,
            images = contents.images.map { image ->
                BackupImage(image, fileIndices.getValue(image.fileName))
            },
            files = files,
            matchEdges = contents.matchEdges,
            features = contents.features,
            sequences = contents.sequences,
        )
    }

    private fun readSequences(): List<BackupSequence> {
        val sqlite = database.openHelper.readableDatabase
        return sqlite.query(
            "SELECT name, seq FROM sqlite_sequence " +
                "WHERE name IN ('coins', 'coin_images')",
        ).use { cursor ->
            val sequences = mutableListOf<BackupSequence>()
            while (cursor.moveToNext()) {
                sequences += BackupSequence(
                    name = cursor.getString(0).orEmpty(),
                    value = cursor.getLong(1),
                )
            }
            sequences
        }
    }

    private suspend fun <T> withPreparedBackup(
        uri: Uri,
        expectedArchiveChecksum: String? = null,
        block: suspend (PreparedBackup) -> T,
    ): T = withContext(Dispatchers.IO) {
        cleanStaleTemporaryArchives()
        val temporaryArchive = File.createTempFile(
            "coin_backup_",
            ".zip",
            appContext.cacheDir,
        )
        var zip: ZipFile? = null
        try {
            copyUriToFile(uri, temporaryArchive)
            val checksum = sha256(temporaryArchive).toHexString()
            if (!expectedArchiveChecksum.isNullOrEmpty() && checksum != expectedArchiveChecksum) {
                throw BackupFormatException("The selected backup changed; choose it again")
            }
            zip = ZipFile(temporaryArchive)
            val manifest = zip.getEntry(COIN_BACKUP_MANIFEST_ENTRY)
                ?: throw BackupFormatException("The archive has no CoinChecker manifest")
            val snapshot = readManifest(zip, manifest)
            validateArchiveEntries(zip, snapshot)
            block(PreparedBackup(snapshot, zip, checksum))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: BackupException) {
            throw exception
        } catch (exception: Exception) {
            throw BackupException("The backup could not be processed", exception)
        } finally {
            runCatching { zip?.close() }
            temporaryArchive.delete()
        }
    }

    private fun readManifest(zip: ZipFile, entry: ZipEntry): CoinBackupSnapshot {
        if (entry.size > MAX_MANIFEST_BYTES) {
            throw BackupFormatException("The backup manifest is too large")
        }
        val bytes = zip.getInputStream(entry).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) throw IOException("Backup manifest stream made no progress")
                total += count
                if (total > MAX_MANIFEST_BYTES) {
                    throw BackupFormatException("The backup manifest is too large")
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        return BackupArchiveCodec.read(ByteArrayInputStream(bytes))
    }

    private fun cleanStaleTemporaryArchives() {
        val cutoff = System.currentTimeMillis() - STALE_TEMP_FILE_AGE_MS
        appContext.cacheDir.listFiles { file ->
            file.isFile &&
                (file.name.startsWith("coin_backup_") || file.name.startsWith("coin_export_")) &&
                file.name.endsWith(".zip") &&
                file.lastModified() < cutoff
        }?.forEach { it.delete() }
    }

    private fun copyUriToFile(uri: Uri, destination: File) {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw BackupException("The selected backup file could not be opened")
        input.use { source ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    if (count == 0) throw IOException("Input stream made no progress")
                    total += count
                    if (total > MAX_ARCHIVE_BYTES) {
                        throw BackupFormatException("The backup archive is too large")
                    }
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    private fun validateArchiveEntries(zip: ZipFile, snapshot: CoinBackupSnapshot) {
        var declaredImageBytes = 0L
        snapshot.files.forEach { file ->
            if (file.sizeBytes <= 0L ||
                file.sizeBytes > MAX_IMAGE_BYTES ||
                declaredImageBytes > MAX_TOTAL_IMAGE_BYTES - file.sizeBytes
            ) {
                throw BackupFormatException("The archive contains too much photo data")
            }
            declaredImageBytes += file.sizeBytes
        }
        val expectedEntries = mutableSetOf(COIN_BACKUP_MANIFEST_ENTRY)
        snapshot.files.indices.forEach { index ->
            expectedEntries += COIN_BACKUP_IMAGE_ENTRY_PREFIX + index
        }
        val actualEntries = mutableSetOf<String>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory || !actualEntries.add(entry.name) || entry.name !in expectedEntries) {
                throw BackupFormatException("The archive contains an unexpected entry")
            }
        }
        if (actualEntries != expectedEntries) {
            throw BackupFormatException("The archive is missing one or more photos")
        }
        snapshot.files.forEachIndexed { index, file ->
            val entry = zip.getEntry(COIN_BACKUP_IMAGE_ENTRY_PREFIX + index)
                ?: throw BackupFormatException("The archive is missing a photo")
            if (entry.size >= 0L && entry.size != file.sizeBytes) {
                throw BackupFormatException("A photo has an unexpected size")
            }
            zip.getInputStream(entry).use { input ->
                copyAndVerify(input, null, file)
            }
        }
    }

    private suspend fun restorePrepared(
        prepared: PreparedBackup,
        mode: RestoreMode,
    ): BackupSummary {
        if (mode == RestoreMode.IF_EMPTY && hasExistingData()) {
            throw BackupConflictException("The app already contains collection data")
        }
        cleanupOrphanedRestoredFiles()
        val snapshot = prepared.snapshot
        val previousImages = database.backupDao().findAllImages()
        val previousLanguage = languageRepository.getLanguage()
        val previousMatching = matchingSettingsRepository.getSettings()
        val createdFiles = mutableListOf<File>()
        val temporaryFiles = mutableListOf<File>()
        var settingsTouched = false
        var committed = false
        try {
            val restoredFileNames = mutableListOf<String>()
            snapshot.files.forEachIndexed { index, file ->
                val destination = newRestoreDestination()
                if (!destination.createNewFile()) {
                    throw BackupException("A restored photo could not be allocated safely")
                }
                createdFiles += destination
                val temporary = File.createTempFile(
                    "coin_output_restore_",
                    ".tmp",
                    destination.parentFile,
                )
                temporaryFiles += temporary
                val entry = prepared.zip.getEntry(COIN_BACKUP_IMAGE_ENTRY_PREFIX + index)
                    ?: throw BackupFormatException("The archive is missing a photo")
                prepared.zip.getInputStream(entry).use { input ->
                    FileOutputStream(temporary).use { output ->
                        copyAndVerify(input, output, file)
                    }
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(temporary.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw BackupFormatException("A photo in the archive is not a valid image")
                }
                if (!temporary.renameTo(destination)) {
                    throw BackupException("A restored photo could not be moved into private storage")
                }
                temporaryFiles -= temporary
                restoredFileNames += destination.name
            }
            val restoredImages = snapshot.images.map { backupImage ->
                backupImage.entity.copy(
                    fileName = restoredFileNames[backupImage.fileIndex],
                )
            }

            settingsTouched = true
            languageRepository.updateLanguage(AppLanguage.fromLanguageTag(snapshot.languageTag))
            matchingSettingsRepository.updateSettings(
                MatchingSettings(snapshot.similarityThresholdPercent),
            )
            withContext(NonCancellable) {
                database.withTransaction {
                    if (mode == RestoreMode.IF_EMPTY && hasExistingData()) {
                        throw BackupConflictException("The app already contains collection data")
                    }
                    val backupDao = database.backupDao()
                    // Child rows must be removed before their parents because of CASCADE keys.
                    backupDao.deleteAllImageFeatures()
                    backupDao.deleteAllMatchEdges()
                    backupDao.deleteAllCoinImages()
                    backupDao.deleteAllCoins()
                    if (snapshot.coins.isNotEmpty()) backupDao.insertCoins(snapshot.coins)
                    if (restoredImages.isNotEmpty()) backupDao.insertCoinImages(restoredImages)
                    if (snapshot.matchEdges.isNotEmpty()) {
                        backupDao.insertMatchEdges(snapshot.matchEdges)
                    }
                    if (snapshot.features.isNotEmpty()) {
                        backupDao.insertFeatures(snapshot.features)
                    }
                    restoreSequences(snapshot)
                }
            }
            committed = true
            withContext(NonCancellable) {
                cleanupReplacedImages(previousImages)
            }
            return snapshot.summary
        } catch (exception: CancellationException) {
            if (!committed) rollbackRestore(createdFiles, previousLanguage, previousMatching, settingsTouched)
            throw exception
        } catch (exception: Exception) {
            if (!committed) rollbackRestore(createdFiles, previousLanguage, previousMatching, settingsTouched)
            if (exception is BackupException) throw exception
            throw BackupException("The restore failed; the existing collection was kept", exception)
        } finally {
            temporaryFiles.forEach { it.delete() }
        }
    }

    private fun newRestoreDestination(): File {
        repeat(20) {
            val candidate = storage.fileFor("coin_restored_${UUID.randomUUID()}.jpg")
            if (!candidate.exists()) return candidate
        }
        throw BackupException("A restored photo name could not be allocated")
    }

    private fun restoreSequences(snapshot: CoinBackupSnapshot) {
        val sqlite = database.openHelper.writableDatabase
        sqlite.execSQL("DELETE FROM sqlite_sequence WHERE name IN ('coins', 'coin_images')")
        val savedSequences = snapshot.sequences.associateBy { it.name }
        val maxCoinId = snapshot.coins.maxOfOrNull { it.id } ?: 0L
        val maxImageId = snapshot.images.maxOfOrNull { it.entity.id } ?: 0L
        listOf(
            "coins" to maxOf(savedSequences["coins"]?.value ?: 0L, maxCoinId),
            "coin_images" to maxOf(savedSequences["coin_images"]?.value ?: 0L, maxImageId),
        ).forEach { (name, value) ->
            if (value > 0L) {
                sqlite.execSQL(
                    "INSERT INTO sqlite_sequence (name, seq) VALUES (?, ?)",
                    arrayOf<Any?>(name, value),
                )
            }
        }
    }

    private suspend fun hasExistingData(): Boolean =
        database.backupDao().findCoins().isNotEmpty() ||
            database.backupDao().findAllImages().isNotEmpty() ||
            database.backupDao().findAllMatchEdges().isNotEmpty() ||
            database.backupDao().findAllFeatures().isNotEmpty()

    private suspend fun cleanupOrphanedRestoredFiles() {
        try {
            val referencedFiles = database.backupDao().findAllImages().map { it.fileName }.toSet()
            val directory = storage.fileFor("coin_restored_probe.jpg").parentFile ?: return
            directory.listFiles { file ->
                file.isFile &&
                    file.name.startsWith("coin_restored_") &&
                    file.name.endsWith(".jpg") &&
                    file.name !in referencedFiles
            }?.forEach { it.delete() }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // If references cannot be read, preserve every file rather than risking data loss.
        }
    }

    private suspend fun cleanupReplacedImages(previousImages: List<CoinImageEntity>) {
        try {
            val currentFileNames = database.backupDao().findAllImages().map { it.fileName }.toSet()
            previousImages.map { it.fileName }.distinct()
                .filter { it !in currentFileNames }
                .forEach { fileName ->
                    try {
                        storage.delete(fileName)
                    } catch (_: Exception) {
                        // Orphaned files are safe to clean later; they are not referenced by Room.
                    }
                }
        } catch (_: Exception) {
            // The database commit is already complete; cleanup must not change its result.
        }
    }

    private fun rollbackRestore(
        createdFiles: List<File>,
        previousLanguage: AppLanguage,
        previousMatching: MatchingSettings,
        settingsTouched: Boolean,
    ) {
        createdFiles.forEach { it.delete() }
        if (settingsTouched) {
            runCatching { languageRepository.updateLanguage(previousLanguage) }
            runCatching { matchingSettingsRepository.updateSettings(previousMatching) }
        }
    }

    private fun copyAndVerify(
        input: InputStream,
        output: OutputStream?,
        expected: BackupFile,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) throw IOException("Input stream made no progress")
            total += count
            if (total > expected.sizeBytes || total > MAX_IMAGE_BYTES) {
                throw BackupFormatException("A photo failed its integrity check")
            }
            digest.update(buffer, 0, count)
            output?.write(buffer, 0, count)
        }
        if (total != expected.sizeBytes || !digest.digest().contentEquals(expected.checksum)) {
            throw BackupFormatException("A photo failed its integrity check")
        }
    }

    private fun sha256(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) throw IOException("File stream made no progress")
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest()
    }

    private fun ByteArray.toHexString(): String = joinToString("") { byte ->
        (byte.toInt() and 0xff).toString(16).padStart(2, '0')
    }

    private data class DatabaseContents(
        val coins: List<CoinEntity>,
        val images: List<CoinImageEntity>,
        val matchEdges: List<VisualMatchEdgeEntity>,
        val features: List<ImageFeatureEntity>,
        val sequences: List<BackupSequence>,
    )

    private data class PreparedBackup(
        val snapshot: CoinBackupSnapshot,
        val zip: ZipFile,
        val checksum: String,
    )

    private companion object {
        val restoreMutex = Mutex()
        const val COPY_BUFFER_SIZE = 64 * 1024
        const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
        const val MAX_TOTAL_IMAGE_BYTES = 512L * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 64 * 1024 * 1024
        const val MAX_ARCHIVE_BYTES = 1024L * 1024 * 1024
        const val STALE_TEMP_FILE_AGE_MS = 60 * 60 * 1000L
    }
}
