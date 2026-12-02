package dev.turjo.paperless.core.data

import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.turjo.paperless.core.pdf.PdfExporter
import dev.turjo.paperless.core.model.AnnotationType
import dev.turjo.paperless.core.model.paramsHash
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class RestoreOutcome(val title: String, val status: String, val reason: String? = null)

data class BackupResult(val location: String, val documents: Int, val skipped: Int = 0, val outcomes: List<RestoreOutcome> = emptyList())

@Singleton
class BackupService internal constructor(
    private val database: PaperlessDatabase,
    private val context: Context,
    private val files: FileStore,
    private val writePdf: suspend (DocumentEntity, File) -> Long,
) {
    @Inject
    constructor(
        database: PaperlessDatabase,
        @ApplicationContext context: Context,
        files: FileStore,
        processing: PageProcessing,
    ) : this(database, context, files, scanPdfWriter(database.documentDao(), processing, PdfExporter(context), files))

    private val documents = database.documentDao()
    private val folders = database.folderDao()
    private val tags = database.tagDao()
    private val annotations = database.annotationDao()

    suspend fun backup(treeUri: Uri, folderIds: Set<String>?, progress: (Float) -> Unit): BackupResult =
        backup(SafBackupTree(context.contentResolver, treeUri), folderIds, progress)

    suspend fun restore(treeUri: Uri, progress: (Float) -> Unit): BackupResult =
        restore(SafBackupTree(context.contentResolver, treeUri), progress)

    internal suspend fun backup(tree: BackupTree, folderIds: Set<String>?, progress: (Float) -> Unit): BackupResult =
        withContext(Dispatchers.IO) {
            val availableFolders = folders.observeFolders().first().map { it.folder }
            val selected = folderIds?.toMutableSet()
            if (selected != null) {
                do {
                    val before = selected.size
                    availableFolders.filter { it.parentId in selected }.forEach { selected.add(it.id) }
                } while (selected.size != before)
            }
            val included = availableFolders.filter { selected == null || it.id in selected }
            val parents = included.mapNotNull { it.parentId }.toSet()
            val folderRows = availableFolders.filter { it in included || it.id in parents }
            val rows = documents.observeLibrary(null, false).first().mapNotNull { documents.document(it.id) }
                .filter { !it.isDraft && it.deletedAt == null && (selected == null || it.folderId in selected) }

            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT))
            val name = generateSequence(1) { it + 1 }
                .map { if (it == 1) "Scanly-backup-$stamp" else "Scanly-backup-$stamp ($it)" }
                .first { tree.child(it) == null }
            val destination = tree.directory(name)
            val folderNames = Names()
            val names = folderRows.associate { it.id to folderNames.take(it.name) }
            val unfiled = folderNames.take("Unfiled")
            val directories = mutableMapOf<String, BackupTree>()
            val documentNames = mutableMapOf<String, Names>()
            val result = JSONArray()
            progress(0f)
            for ((index, document) in rows.withIndex()) {
                currentCoroutineContext().ensureActive()
                val folderName = names[document.folderId] ?: unfiled
                val title = documentNames.getOrPut(folderName, ::Names).take(document.title)
                val directory = directories.getOrPut(folderName) { destination.directory(folderName) }.directory(title)
                writeDocument(directory, document, title, result, folderName)
                progress((index + 1f) / (rows.size + 1))
            }

            val documentIds = rows.mapTo(hashSetOf(), DocumentEntity::id)
            val (tagRows, links) = database.withTransaction {
                val links = tags.links().filter { it.documentId in documentIds }
                val linkedTags = links.mapTo(hashSetOf(), DocumentTagEntity::tagId)
                tags.all().filter { selected == null || it.id in linkedTags } to links
            }

            // The manifest is written last so an interrupted export cannot look complete.
            val json = JSONObject()
                .put("schemaVersion", 2)
                .put("folders", JSONArray(folderRows.map(FolderEntity::backupJson)))
                .put("tags", JSONArray(tagRows.map(TagEntity::backupJson)))
                .put("documentTags", JSONArray(links.map {
                    JSONObject().put("documentId", it.documentId).put("tagId", it.tagId)
                }))
                .put("documents", result)
            destination.write("library.json", "application/json") { it.write(json.toString(2).toByteArray()) }
            progress(1f)
            BackupResult(name, rows.size)
        }

    private suspend fun writeDocument(
        directory: BackupTree,
        document: DocumentEntity,
        title: String,
        result: JSONArray,
        folderName: String,
    ) {
        val temp = files.newTempFile(".pdf")
        val revision: Long
        val assets = JSONObject()
        try {
            val restored = restoredReaderPdf(context, document.id, document.updatedAt)
            revision = if (restored != null) {
                assets.put("archive", assetInfo(restored))
                directory.copyIn("$title.pdf", "application/pdf", restored)
                document.updatedAt
            } else {
                writePdf(document, temp).also { assets.put("archive", assetInfo(temp)); directory.copyIn("$title.pdf", "application/pdf", temp) }
            }
        } finally {
            temp.delete()
        }
        val latest = checkNotNull(documents.document(document.id))
        val pages = documents.pages(document.id)
        check(latest.updatedAt == revision && !latest.isDraft && latest.deletedAt == null) {
            "Document changed during backup: ${document.title}"
        }
        val originals = directory.directory("orig")
        val processed = directory.directory("proc")
        val originalAssets = JSONArray()
        val processedAssets = JSONArray()
        for ((index, page) in pages.withIndex()) {
            val filename = "${index + 1}.jpg"
            originalAssets.put(assetInfo(File(page.originalPath)))
            processedAssets.put(assetInfo(File(checkNotNull(page.processedPath))))
            originals.copyIn(filename, "image/jpeg", File(page.originalPath))
            processed.copyIn(filename, "image/jpeg", File(checkNotNull(page.processedPath)))
        }
        check(documents.document(document.id)?.updatedAt == revision) {
            "Document changed during backup: ${document.title}"
        }
        val documentAnnotations = annotations.all("doc:${document.id}")
        val includedSignatures = backUpSignatures(directory, pages, documentAnnotations)
        result.put(latest.backupJson()
            .put("assets", assets.put("originals", originalAssets).put("processed", processedAssets))
            .put("signatureImages", JSONArray(includedSignatures))
            .put("folderDirectory", folderName)
            .put("documentDirectory", title)
            .put("pages", JSONArray(pages.map { page ->
                val ink = files.signaturePlacements(page.id).readSignatures()
                if (ink.isEmpty()) page.backupJson()
                else page.copy(processedHash = page.toModel().paramsHash()).backupJson()
            }))
            .put("annotations", JSONArray(documentAnnotations.map(AnnotationEntity::backupJson))))
    }

    /**
     * Signatures are part of the document: the placements on each scanned page, the reader's signature marks and the
     * images they point at. They go in a "sig" folder beside the pages so a restore can put them back.
     */
    private suspend fun backUpSignatures(directory: BackupTree, pages: List<PageEntity>, marks: List<AnnotationEntity>): List<String> {
        val ids = linkedSetOf<String>()
        var folder: BackupTree? = null
        fun sig() = folder ?: directory.directory("sig").also { folder = it }
        for ((index, page) in pages.withIndex()) {
            val placements = files.signaturePlacements(page.id)
            val list = if (placements.isFile) placements.readSignatures() else emptyList()
            if (list.isEmpty()) continue
            sig().copyIn("page-${index + 1}.json", "application/json", placements)
            ids += list.map { it.signatureId }
        }
        for (mark in marks.filter { it.type == AnnotationType.SIGNATURE.name }) {
            JSONObject(mark.payloadJson).optJSONObject("signature")?.optString("id")?.takeIf { it.isNotEmpty() }?.let(ids::add)
        }
        val included = mutableListOf<String>()
        for (id in ids) {
            val image = placedSignatureFile(context, id)
            if (image.isFile) {
                sig().copyIn("$id.png", "image/png", image)
                included += id
            }
        }
        return included
    }

    internal suspend fun restore(tree: BackupTree, progress: (Float) -> Unit): BackupResult =
        withContext(Dispatchers.IO) {
            val manifest = tree.required("library.json").read().bufferedReader().use { JSONObject(it.readText()) }
            val schema = manifest.optInt("schemaVersion")
            require(schema == 1 || schema == 2) {
                "Unsupported backup schema version: ${manifest.opt("schemaVersion") ?: "missing"}"
            }
            val folderRows = manifest.getJSONArray("folders").objects().map { it.readFolder() }
            val items = manifest.getJSONArray("documents").objects().map(::readBackupDocument)
            require(folderRows.map { it.id }.distinct().size == folderRows.size) { "Duplicate folder ID in backup" }
            require(items.map { it.document.id }.distinct().size == items.size) { "Duplicate document ID in backup" }
            val tagRows = manifest.optJSONArray("tags")?.objects().orEmpty().map { it.readTag() }
            val links = manifest.optJSONArray("documentTags")?.objects().orEmpty().map {
                DocumentTagEntity(it.getString("documentId"), it.getString("tagId"))
            }
            val tagIds = tagRows.mapTo(hashSetOf(), TagEntity::id)
            val documentIds = items.mapTo(hashSetOf()) { it.document.id }
            require(tagIds.size == tagRows.size) { "Duplicate tag ID in backup" }
            require(links.all { it.tagId in tagIds && it.documentId in documentIds }) { "Invalid document tag link" }
            val linksByDocument = links.groupBy(DocumentTagEntity::documentId)
            progress(0f)
            val restoredTagIds = database.withTransaction {
                for (folder in folderRows) {
                    if (folders.folder(folder.id) == null) folders.insert(folder)
                }
                tagRows.associate { tag ->
                    val existing = tags.byName(tag.name)
                    val id = existing?.id ?: run {
                        val availableId = if (tags.byId(tag.id) == null) tag.id else UUID.randomUUID().toString()
                        tags.insert(tag.copy(id = availableId))
                        availableId
                    }
                    tag.id to id
                }
            }
            var skipped = 0
            var restoredCount = 0
            val outcomes = mutableListOf<RestoreOutcome>()
            for ((index, item) in items.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (documents.document(item.document.id) != null) {
                    skipped++
                    val existing = checkNotNull(documents.document(item.document.id))
                    outcomes.add(RestoreOutcome(item.document.title, if (item.document.updatedAt > existing.updatedAt) "conflict" else if (item.document.updatedAt < existing.updatedAt) "skipped older" else "conflict"))
                } else {
                    val restoredLinks = linksByDocument[item.document.id].orEmpty()
                        .map { it.copy(tagId = restoredTagIds.getValue(it.tagId)) }.distinct()
                    try {
                        files.pageCreationLock.withLock { restoreDocument(tree, item, restoredLinks, schema) }
                        restoredCount++
                        outcomes.add(RestoreOutcome(item.document.title, "restored"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        outcomes.add(RestoreOutcome(item.document.title, "failed", e.message ?: "Invalid backup"))
                    }
                }
                progress((index + 1f) / items.size)
            }
            progress(1f)
            BackupResult("", restoredCount, skipped, outcomes)
        }

    /**
     * Puts placements back beside the new page ids and the signature images where the renderer looks for them.
     * Every image the backup lists must be present and decode; an image already in place is reused only if it decodes.
     */
    private suspend fun restoreSignatures(
        sig: BackupTree?,
        pages: List<PageEntity>,
        ids: Map<String, String>,
        marks: List<AnnotationEntity>,
        required: Set<String>,
    ) {
        if (sig == null) {
            require(required.isEmpty()) { "Signature images are missing from the backup" }
            return
        }
        val wanted = linkedSetOf<String>()
        for ((index, page) in pages.withIndex()) {
            val source = sig.child("page-${index + 1}.json") ?: continue
            val target = files.signaturePlacements(ids.getValue(page.id))
            target.parentFile?.mkdirs()
            source.copyOut(target)
            val placements = try { target.readSignatures() } catch (error: Exception) {
                throw IllegalStateException("Signature placements are damaged", error)
            }
            wanted += placements.map { it.signatureId }
        }
        for (mark in marks.filter { it.type == AnnotationType.SIGNATURE.name }) {
            JSONObject(mark.payloadJson).optJSONObject("signature")?.optString("id")?.takeIf { it.isNotEmpty() }
                ?.let(wanted::add)
        }
        for (id in wanted + required) {
            val image = placedSignatureFile(context, id)
            if (image.isFile && decodes(image)) continue
            val stored = sig.child("$id.png")
            if (stored == null) {
                require(id !in required) { "A signature image is missing from the backup" }
                continue
            }
            val staged = File(context.cacheDir, "signature-${UUID.randomUUID()}.png")
            try {
                staged.parentFile?.mkdirs()
                stored.copyOut(staged)
                require(decodes(staged)) { "A signature image is damaged" }
                image.parentFile?.mkdirs()
                staged.copyTo(image, overwrite = true)
            } finally {
                staged.delete()
            }
        }
    }

    private fun decodes(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    private data class BackupDocument(
        val document: DocumentEntity,
        val folderName: String,
        val title: String,
        val pages: List<PageEntity>,
        val annotations: List<AnnotationEntity>,
        val assets: JSONObject?,
        val signatureImages: Set<String> = emptySet(),
    )

    private fun readBackupDocument(json: JSONObject): BackupDocument {
        val document = json.readDocument()
        document.id.checkedName()
        val pages = json.getJSONArray("pages").objects().map { it.readPage(document.id) }
        val annotations = json.getJSONArray("annotations").objects().map { it.readAnnotation() }
        require(pages.map { it.index } == pages.indices.toList()) { "Invalid page order for ${document.title}" }
        require(annotations.all { it.pdfKey == "doc:${document.id}" }) { "Invalid annotation document" }
        return BackupDocument(
            document, json.getString("folderDirectory").checkedName(),
            json.getString("documentDirectory").checkedName(), pages, annotations, json.optJSONObject("assets"),
            json.optJSONArray("signatureImages")?.let { list -> List(list.length(), list::getString).toSet() }.orEmpty(),
        )
    }

    private suspend fun restoreDocument(
        tree: BackupTree,
        item: BackupDocument,
        links: List<DocumentTagEntity>,
        schema: Int,
    ) {
        val document = item.document
        val directory = tree.required(item.folderName).required(item.title)
        val originals = directory.required("orig")
        val processed = directory.required("proc")
        val ids = remapPageIds(item.pages)
        require(ids.size == item.pages.size) { "Duplicate page ID in backup" }
        val archive = restoredReaderPdfPath(context, document.id, document.updatedAt)
        var committed = false
        var archiveCreated = false
        val staging = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply { check(mkdirs()) }
        try {
            val stagedOriginals = item.pages.indices.map { index ->
                File(staging, "original-$index").also { originals.required("${index + 1}.jpg").copyOut(it); validateAsset(it, item.assets?.optJSONArray("originals")?.optJSONObject(index), schema, true) }
            }
            val stagedProcessed = item.pages.indices.map { index ->
                File(staging, "processed-$index").also { processed.required("${index + 1}.jpg").copyOut(it); validateAsset(it, item.assets?.optJSONArray("processed")?.optJSONObject(index), schema, true) }
            }
            val stagedArchive = File(staging, "archive.pdf")
            directory.required("${item.title}.pdf").copyOut(stagedArchive)
            validateAsset(stagedArchive, item.assets?.optJSONObject("archive"), schema, false)
            val restored = item.pages.mapIndexed { index, page ->
                val id = ids.getValue(page.id)
                val original = files.originalFile(id)
                val processedFile = files.processedFile(id)
                original.parentFile?.mkdirs()
                stagedOriginals[index].copyTo(original)
                stagedProcessed[index].copyTo(processedFile)
                page.copy(
                    id = id, originalPath = original.path, processedPath = processedFile.path,
                    idFrontId = page.idFrontId.remapIdSources(ids),
                )
            }
            archive.parentFile?.mkdirs()
            // A retry after a killed restore finds the archive it left behind; the document row is what claims it.
            archiveCreated = true
            stagedArchive.copyTo(archive, overwrite = true)
            restoreSignatures(directory.child("sig"), item.pages, ids, item.annotations, item.signatureImages)
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                database.withTransaction {
                    documents.insertDocument(document.copy(coverPageId = ids[document.coverPageId]))
                    restored.forEach { documents.insertPage(it) }
                    tags.insertLinks(links)
                    if (item.annotations.isNotEmpty()) annotations.insert(item.annotations)
                }
                committed = true
            }
        } finally {
            staging.deleteRecursively()
            if (!committed) {
                if (archiveCreated) archive.delete()
                ids.values.forEach(files::deletePageFiles)
            }
        }
    }
}

internal fun restoredReaderPdfDir(context: Context, id: String): File {
    val name = UUID.nameUUIDFromBytes(id.toByteArray())
    return File(context.filesDir, "backup/restored-pdfs/$name")
}

private fun restoredReaderPdfPath(context: Context, id: String, revision: Long): File =
    File(restoredReaderPdfDir(context, id), "$revision.pdf")

internal fun restoredReaderPdf(context: Context, id: String, revision: Long): File? =
    restoredReaderPdfPath(context, id, revision).takeIf { it.isFile }

private fun String.checkedName(): String {
    require(isNotEmpty() && this != "." && this != ".." && '/' !in this && '\\' !in this && '\u0000' !in this) {
        "Invalid path in backup"
    }
    return this
}

private fun BackupTree.required(name: String): BackupTree =
    child(name.checkedName()) ?: throw IOException("Backup entry missing: $name")

private suspend fun BackupTree.copyIn(name: String, mime: String, file: File) {
    val job = currentCoroutineContext()
    write(name, mime) { output -> file.inputStream().use { it.copyCancellable(output, job::ensureActive) } }
}

private suspend fun BackupTree.copyOut(file: File) {
    val job = currentCoroutineContext()
    file.parentFile?.mkdirs()
    read().use { input -> file.outputStream().use { input.copyCancellable(it, job::ensureActive) } }
}

private const val MAX_BACKUP_ASSET_BYTES = 512L * 1024 * 1024

private fun assetInfo(file: File): JSONObject = JSONObject()
    .put("size", file.length()).put("sha256", sha256(file))

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun validateAsset(file: File, info: JSONObject?, schema: Int, image: Boolean) {
    require(file.length() in 1..MAX_BACKUP_ASSET_BYTES) { "Asset is empty or exceeds 512 MiB" }
    if (schema >= 2) {
        require(info != null && info.optLong("size", -1) == file.length()) { "Asset size mismatch" }
        require(info.getString("sha256").equals(sha256(file), ignoreCase = true)) { "Asset checksum mismatch" }
    }
    if (image) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "Invalid image" }
    } else {
        PDDocument.load(file).use { require(it.numberOfPages > 0) { "Empty PDF" } }
    }
}

private fun InputStream.copyCancellable(output: OutputStream, check: () -> Unit) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        check()
        val bytes = read(buffer)
        if (bytes < 0) return
        total += bytes
        require(total <= MAX_BACKUP_ASSET_BYTES) { "Asset exceeds 512 MiB" }
        output.write(buffer, 0, bytes)
    }
}

private class Names {
    private val used = hashSetOf("library.json")

    fun take(title: String): String {
        val cleaned = title.map { char ->
            if (char in "<>:\"/\\|?*" || char.isISOControl()) '_' else char
        }.joinToString("").take(64).trim(' ', '.').ifBlank { "Untitled" }
        val stem = if (Regex("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\.|$)").containsMatchIn(cleaned)) {
            "_$cleaned"
        } else cleaned
        return generateSequence(1) { it + 1 }.map { if (it == 1) stem else "$stem ($it)" }
            .first { used.add(it.lowercase(Locale.ROOT)) }
    }
}

