package com.emptor.engine.config

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.emptor.engine.analyze.ModelConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 模型接入参数的运行期存储（P31）。
 *
 * 装包的人不该为了换一次 key 重新打包：`local.properties` 里的 `emptor.model.*` 在构建期
 * 被写进 BuildConfig，APK 一出门就等于把 key 交出去了。这里改成运行期填：
 *
 * - 界面（A 的设置页）调 [save]，下一个任务起生效（`EmptorApplication.reloadEngine()`）；
 * - 值用 Android Keystore 的 AES-256-GCM 加密后落 SharedPreferences，明文不进磁盘；
 * - Keystore 里的密钥被系统清掉（恢复出厂、锁屏密码变更导致的失效）时 [load] 返回 null，
 *   退回 BuildConfig 或离线包，**不抛异常、不崩**。
 *
 * 这一层不碰 [com.emptor.engine.api.EngineApi]：它不属于四接口契约，改它不需要升 schema_version。
 * 密钥材料与 `ModelConfig` 字段一一对应，`timeoutSeconds/maxTokens/jsonMode` 仍用默认值——
 * 演示阶段没必要让用户调超时。
 */
class ModelConfigStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 有没有人填过（哪怕填错了）。给设置页决定显示「已配置」还是「用打包时的 key」。 */
    fun hasStored(): Boolean = prefs.contains(KEY_BLOB)

    /**
     * 读出运行期配置。没填过、解不开、字段不全，一律返回 null——
     * 调用方接 `?: ModelConfig.fromBuildConfig()` 即可。
     */
    fun load(): ModelConfig? {
        val blob = prefs.getString(KEY_BLOB, null) ?: return null
        val plain = runCatching { decrypt(blob) }.getOrElse { e ->
            // 解不开通常意味着 Keystore 密钥已失效；留着密文只会每次启动都失败一次。
            Log.w(TAG, "模型配置解密失败，已清空：${e.javaClass.simpleName}")
            prefs.edit().remove(KEY_BLOB).apply()
            return null
        }
        val config = runCatching { parse(plain) }.getOrNull() ?: return null
        return config.takeIf { it.configured }
    }

    /** 存一份配置；空串字段按「没填」处理，三个都空等于 [clear]。 */
    fun save(config: ModelConfig) {
        if (!config.configured) {
            clear()
            return
        }
        val plain = buildString {
            append(FIELD_BASE_URL).append('=').append(config.baseUrl.trim()).append('\n')
            append(FIELD_API_KEY).append('=').append(config.apiKey.trim()).append('\n')
            append(FIELD_MODEL).append('=').append(config.model.trim()).append('\n')
        }
        prefs.edit().putString(KEY_BLOB, encrypt(plain)).apply()
    }

    fun save(baseUrl: String, apiKey: String, model: String) {
        save(ModelConfig(baseUrl = baseUrl, apiKey = apiKey, model = model))
    }

    fun clear() {
        prefs.edit().remove(KEY_BLOB).apply()
    }

    // ---- 加解密 ----

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return b64(iv) + SEP + b64(body)
    }

    private fun decrypt(blob: String): String {
        val parts = blob.split(SEP, limit = 2)
        require(parts.size == 2) { "配置格式不对" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val body = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun parse(plain: String): ModelConfig? {
        val fields = plain.lineSequence()
            .mapNotNull { line ->
                val at = line.indexOf('=')
                if (at <= 0) null else line.substring(0, at) to line.substring(at + 1)
            }
            .toMap()
        return ModelConfig(
            baseUrl = fields[FIELD_BASE_URL].orEmpty(),
            apiKey = fields[FIELD_API_KEY].orEmpty(),
            model = fields[FIELD_MODEL].orEmpty(),
        )
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private companion object {
        const val TAG = "EmptorModelConfig"
        const val PREFS_NAME = "emptor_model_config"
        const val KEY_BLOB = "model_config_v1"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "emptor.model.config"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val SEP = ":"
        const val FIELD_BASE_URL = "baseUrl"
        const val FIELD_API_KEY = "apiKey"
        const val FIELD_MODEL = "model"
    }
}