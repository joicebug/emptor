package com.emptor.collect.capture

import android.content.ContentResolver
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.Path
import java.util.Comparator
import java.util.UUID
import java.util.logging.Logger

enum class SourceKind { IMAGE, TEXT, A11Y_TREE }

enum class Trigger { USER_SHARE, USER_CAPTURE, USER_PASTE, AUTO_OBSERVE, AUTO_CAPTURE }

enum class Provenance { USER_NOTE, OBSERVED, SHARED }

data class CaptureSource(
    val sessionId: String?,
    val sourceApp: String,
    val capturedAt: Long = System.currentTimeMillis(),
)

data class CaptureBundle(val file: File, val truncated: Boolean = false)

class CaptureException(val code: String, message: String) : IOException(message)

private val SESSION_ID = Regex("""ses_[0-9]{8}_[a-z0-9]+""")

internal fun isValidSessionId(sessionId: String?): Boolean = sessionId != null && SESSION_ID.matches(sessionId)

internal fun requireSessionId(sessionId: String?): String {
    if (!isValidSessionId(sessionId)) {
        throw CaptureException("E_SESSION_MISSING", "需要 D 提供有效的会话 ID")
    }
    return requireNotNull(sessionId)
}

/** Writes input files under the app-private root shared with D for CaptureBundle handoff. */
class CaptureBundleWriter private constructor(
    private val privateRoot: File,
    private val publish: (() -> Unit) -> Unit,
) {
    constructor(privateRoot: File) : this(privateRoot, { commit -> commit() })

    // Scope the check to this write. Only the final manifest rename needs the session lock.
    internal fun guardedBy(lock: Any, current: () -> Boolean) = CaptureBundleWriter(privateRoot) { commit ->
        synchronized(lock) {
            if (!current()) throw CaptureException("E_READ_STOPPED", "采集窗口已切换")
            commit()
        }
    }

    /** Call once on process startup, before starting any writer for this private root. */
    fun cleanInterruptedWrites() {
        val materials = File(privateRoot, "materials").toPath()
        if (!Files.isDirectory(materials, NOFOLLOW_LINKS)) return
        Files.newDirectoryStream(materials).use { sessions ->
            for (session in sessions) {
                if (SESSION_ID.matches(session.fileName.toString()) && Files.isDirectory(session, NOFOLLOW_LINKS)) {
                    cleanSession(session)
                }
            }
        }
    }

    private fun cleanSession(session: Path) {
        Files.newDirectoryStream(session).use { entries ->
            for (entry in entries) {
                val name = entry.fileName.toString()
                if (PENDING_DIR.matches(name) && Files.isDirectory(entry, NOFOLLOW_LINKS)) {
                    Files.walk(entry).use { files ->
                        files.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                    }
                } else {
                    val stem = PAYLOAD_FILE.matchEntire(name)?.groupValues?.get(1) ?: continue
                    if (Files.isRegularFile(entry, NOFOLLOW_LINKS) &&
                        !Files.exists(session.resolve("$stem.bundle.json"), NOFOLLOW_LINKS)
                    ) Files.deleteIfExists(entry)
                }
            }
        }
    }

    fun writeText(
        source: CaptureSource,
        text: String,
        trigger: Trigger = Trigger.USER_PASTE,
        provenance: Provenance = if (trigger == Trigger.USER_SHARE) Provenance.SHARED else Provenance.USER_NOTE,
    ): CaptureBundle {
        if (trigger != Trigger.USER_PASTE && trigger != Trigger.USER_SHARE) {
            throw CaptureException("E_INVALID_ACTION", "文字材料只支持粘贴或系统分享")
        }
        if (trigger == Trigger.USER_SHARE && provenance != Provenance.SHARED) {
            throw CaptureException("E_INVALID_ACTION", "系统分享的文字来源必须为 SHARED")
        }
        return writeBundle(source, SourceKind.TEXT, trigger, provenance, "txt") { raw ->
            writeUtf8(raw, text)
            false
        }
    }

    /** Copy while the calling activity still holds the URI grant. Call from a worker thread. */
    fun writeImage(
        source: CaptureSource,
        resolver: ContentResolver,
        uri: Uri,
        trigger: Trigger,
        declaredMimeType: String? = null,
    ): CaptureBundle {
        requireSessionId(source.sessionId)
        val mimeType = resolver.getType(uri)?.takeUnless { it == "image/*" || it == "application/octet-stream" }
        return writeImage(source, mimeType ?: declaredMimeType, trigger) {
            resolver.openInputStream(uri) ?: throw IOException("无法读取图片 URI")
        }
    }

    fun writeImage(
        source: CaptureSource,
        mimeType: String?,
        trigger: Trigger,
        openImage: () -> InputStream,
    ): CaptureBundle {
        require(trigger in IMAGE_TRIGGERS)
        requireSessionId(source.sessionId)
        val extension = when (mimeType?.lowercase()) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            else -> throw CaptureException("E_INVALID_ACTION", "不支持的图片类型")
        }
        val provenance = if (trigger == Trigger.USER_SHARE) Provenance.SHARED else Provenance.OBSERVED
        return writeBundle(source, SourceKind.IMAGE, trigger, provenance, extension) { raw ->
            copyRaw(raw, openImage)
            false
        }
    }

    /** The optional PNG must use the same window snapshot and coordinate space as the tree. */
    fun writeTree(
        source: CaptureSource,
        root: CaptureNode,
        openScreenshot: (() -> InputStream)? = null,
    ): CaptureBundle = writeTree(source, CaptureTree(root), openScreenshot = openScreenshot)

    fun writeTree(
        source: CaptureSource,
        observed: CaptureTree,
        trigger: Trigger = Trigger.USER_CAPTURE,
        openScreenshot: (() -> InputStream)? = null,
    ): CaptureBundle {
        require(trigger == Trigger.USER_CAPTURE || trigger == Trigger.AUTO_OBSERVE)
        val captured = observed.readScreenshot
        val screenshot = openScreenshot ?: captured?.png?.let { png -> { png.inputStream() } }
        val bundle = try {
            writeBundle(source, SourceKind.A11Y_TREE, trigger, Provenance.OBSERVED, "json", screenshot, observed) { raw ->
                val tree = CaptureTreeJson().serialize(observed.root)
                if (observed.truncated) tree.put("truncated", true)
                writeUtf8(raw, tree.toString())
                tree.getBoolean("truncated")
            }
        } catch (failure: Exception) {
            if (captured != null) reportScreenshot(source.capturedAt, ReadScreenshotStatus.BUNDLE_WRITE_FAILED)
            throw failure
        } finally {
            observed.readScreenshot = null
            observed.mayPublish = null
        }
        if (captured != null) reportScreenshot(source.capturedAt, captured.status)
        return bundle
    }

    private fun writeBundle(
        source: CaptureSource,
        kind: SourceKind,
        trigger: Trigger,
        provenance: Provenance,
        extension: String,
        openScreenshot: (() -> InputStream)? = null,
        observed: CaptureTree? = null,
        writeRaw: (File) -> Boolean,
    ): CaptureBundle {
        val sessionId = requireSessionId(source.sessionId)
        require(source.sourceApp.isNotBlank()) { "source_app 不能为空" }
        require(source.capturedAt >= 0) { "captured_at 必须是非负毫秒时间戳" }

        val relativeDir = "materials/$sessionId"
        val sessionDir = File(privateRoot, relativeDir)
        Files.createDirectories(sessionDir.toPath())
        val staging = Files.createTempDirectory(sessionDir.toPath(), ".pending-").toFile()
        val stem = "cap_" + captureId(source.capturedAt)
        val raw = File(staging, "$stem.$extension")
        val bundle = File(staging, "$stem.bundle.json")
        val screenshot = openScreenshot?.let { File(staging, "$stem.png") }
        val published = mutableListOf<File>()
        try {
            val truncated = writeRaw(raw)
            val metadata = JSONObject()
                .put("schema_version", "1.2")
                .put("session_id", sessionId)
                .put("source_app", source.sourceApp)
                .put("captured_at", source.capturedAt)
                .put("source_kind", kind.name)
                .put("trigger", trigger.name)
                .put("provenance", provenance.name)
                .put("raw_path", "$relativeDir/" + raw.name)
                .put("masked", 0)
            if (screenshot != null) {
                copyRaw(screenshot, openScreenshot)
                metadata.put("screenshot_path", "$relativeDir/" + screenshot.name)
            }
            if (truncated) metadata.put("truncated", true)
            bundle.writeText(metadata.toString())

            for (payload in listOfNotNull(raw, screenshot)) {
                val target = File(sessionDir, payload.name)
                Files.move(payload.toPath(), target.toPath())
                published.add(target)
            }
            val result = File(sessionDir, bundle.name)
            val round = observed?.round
            if (round == null) {
                publish { Files.move(bundle.toPath(), result.toPath(), ATOMIC_MOVE) }
            } else {
                val allowed = observed.mayPublish?.invoke() == true
                synchronized(round) {
                    if (!allowed || !round.accepts(sessionId, source.sourceApp, round.options)) {
                        throw CaptureException("E_READ_STOPPED", "采集轮次已结束")
                    }
                    publish { Files.move(bundle.toPath(), result.toPath(), ATOMIC_MOVE) }
                }
            }
            return CaptureBundle(result, truncated)
        } catch (failure: Exception) {
            published.forEach { it.delete() }
            throw failure
        } finally {
            staging.listFiles().orEmpty().forEach { it.delete() }
            staging.delete()
        }
    }

    private fun writeUtf8(target: File, text: String) {
        if (text.length > MAX_CAPTURE_FILE_BYTES) throw tooLarge()
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_CAPTURE_FILE_BYTES) throw tooLarge()
        target.writeBytes(bytes)
    }

    private fun copyRaw(target: File, open: () -> InputStream) {
        open().use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(8 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_CAPTURE_FILE_BYTES) throw tooLarge()
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    private fun tooLarge() = CaptureException("E_TOO_LARGE", "单文件不得超过 20 MiB")

    private fun reportScreenshot(capturedAt: Long, status: ReadScreenshotStatus) {
        SCREENSHOT_LOG.info("captured_at=$capturedAt status=${status.category} reason=${status.name}")
    }

    private companion object {
        // Pending bundles are scanned in filename order. UUIDv7 keeps the same filename shape
        // and orders each batch by the sampling clock, even if disk writes finished out of order.
        fun captureId(millis: Long): UUID {
            val random = UUID.randomUUID()
            val time = millis.coerceAtMost(0xffffffffffffL) shl 16
            return UUID(time or 0x7000L or (random.mostSignificantBits and 0xfffL), random.leastSignificantBits)
        }

        val IMAGE_TRIGGERS = setOf(Trigger.USER_SHARE, Trigger.USER_CAPTURE, Trigger.AUTO_CAPTURE)
        val SCREENSHOT_LOG = Logger.getLogger("EmptorReadPage")
        val PENDING_DIR = Regex("""\.pending-[0-9]+""")
        val PAYLOAD_FILE = Regex("""(cap_[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\.(?:jpg|png|webp|heic|heif|txt|json)""")
    }
}

internal const val MAX_CAPTURE_FILE_BYTES = 20 * 1024 * 1024
