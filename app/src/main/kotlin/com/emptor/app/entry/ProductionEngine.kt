package com.emptor.app.entry

import android.content.Context
import android.net.Uri
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.UriReader
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Production injection of D's real session, material and job APIs.
 *
 * IMPORTANT: no network-capable Pipeline / ModelClient is attached here yet.
 * D has not implemented the promised L2/L3 out-bound redaction gate: checking
 * masked=1 against masked_path alone does NOT protect masked=0 raw materials.
 * Enabling an external model from :app would upload unredacted user content.
 * Until D owns and verifies that gate, DONE means accepted/stored, not analyzed.
 */
internal fun createProductionEngine(context: Context): EngineApi {
    val app = context.applicationContext
    val root = File(app.filesDir, "engine")
    val uriReader = UriReader { uri ->
        try {
            app.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                // Bound allocations even if a shared content provider streams endless data.
                // One byte above the 20 MB limit lets D return E_TOO_LARGE.
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var remaining = 20 * 1024 * 1024 + 1
                while (remaining > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size, remaining))
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    remaining -= n
                }
                output.toByteArray()
            }
        } catch (_: Exception) {
            null // D maps unreadable or revoked content URIs to E_NOT_FOUND.
        }
    }
    return EngineApiImpl(rootDir = root, uriReader = uriReader)
}
