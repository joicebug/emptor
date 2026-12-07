package com.emptor.collect.preview

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.emptor.collect.capture.Provenance
import com.emptor.collect.capture.SystemScreenshotObserver
import com.emptor.collect.capture.Trigger

internal sealed interface SharedMaterial {
    data class Text(val value: String) : SharedMaterial
    data class Image(val uri: Uri, val mimeType: String) : SharedMaterial
}

class MainActivity : ComponentActivity() {
    private val preview get() = application as CapturePreviewApp
    private var sharedMaterial by mutableStateOf<SharedMaterial?>(null)
    private var pickedForSession: String? = null
    private var screenshotSession: String? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val expectedSession = pickedForSession
        pickedForSession = null
        if (uri != null) {
            if (expectedSession == null || expectedSession != preview.current?.id) {
                preview.show("会话已切换，请重新选择图片")
            } else {
                preview.addImage(uri, Trigger.USER_CAPTURE)
            }
        }
    }

    private val allowNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) preview.show("请开启采集通知，读屏时可在通知栏停止")
        else if (preview.autoCapture.enabled) preview.captureService?.refreshOptions()
        else preview.startRead()
    }

    private val allowScreenshotAccess = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val sessionId = screenshotSession
        screenshotSession = null
        preview.watchScreenshot(sessionId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pickedForSession = savedInstanceState?.getString("pickedForSession")
        screenshotSession = savedInstanceState?.getString("screenshotSession")
        readShare(intent)
        setContent {
            CaptureHome(
                preview = preview,
                sharedMaterial = sharedMaterial,
                onConfirmShare = ::saveShare,
                onDiscardShare = ::clearShare,
                onChooseImage = {
                    pickedForSession = preview.current?.id
                    if (pickedForSession != null) pickImage.launch("image/*")
                },
                onAccessibilitySettings = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onNotificationSettings = {
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                },
                onStartRead = ::requestRead,
                onWatchScreenshot = ::requestScreenshot,
                onSaveAutoCapture = { options ->
                    preview.configureAutoCapture(options)
                    if (notificationPermissionNeeded()) allowNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        preview.captureService?.checkNotificationSetting()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pickedForSession", pickedForSession)
        outState.putString("screenshotSession", screenshotSession)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readShare(intent)
    }

    private fun requestRead() {
        if (notificationPermissionNeeded()) allowNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        else preview.startRead()
    }

    private fun requestScreenshot() {
        val sessionId = preview.current?.id ?: return
        if (SystemScreenshotObserver.hasFullImageAccess(this)) {
            preview.watchScreenshot(sessionId)
            return
        }
        screenshotSession = sessionId
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        allowScreenshotAccess.launch(permissions)
    }

    private fun notificationPermissionNeeded(): Boolean = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun readShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val mimeType = intent.type.orEmpty()
        sharedMaterial = try {
            when {
                mimeType.startsWith("image/") -> IntentCompat.getParcelableExtra(
                    intent, Intent.EXTRA_STREAM, Uri::class.java,
                )?.takeIf { it.scheme == "content" }?.let { SharedMaterial.Image(it, mimeType) }
                mimeType == "text/plain" -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                    ?.toString()?.takeIf(String::isNotBlank)?.let { SharedMaterial.Text(it) }
                else -> null
            }
        } catch (_: RuntimeException) {
            null
        }
        if (sharedMaterial == null) preview.show("这份分享无法读取，请重新选择图片或文本")
    }

    private fun saveShare() {
        if (preview.current == null || preview.busy) return
        val material = sharedMaterial ?: return
        val onSaved: () -> Unit = { if (sharedMaterial === material) clearShare() }
        when (material) {
            is SharedMaterial.Text -> preview.addText(material.value, Provenance.SHARED, Trigger.USER_SHARE, onSaved)
            is SharedMaterial.Image -> preview.addImage(material.uri, Trigger.USER_SHARE, material.mimeType, onSaved)
        }
    }

    private fun clearShare() {
        sharedMaterial = null
        setIntent(Intent(this, MainActivity::class.java))
    }
}
