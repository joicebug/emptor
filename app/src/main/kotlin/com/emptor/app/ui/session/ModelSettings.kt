package com.emptor.app.ui.session

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.emptor.engine.analyze.ModelConfig
import java.net.URI
import com.emptor.engine.config.ModelConfigStore
import com.emptor.app.entry.ModelProbe
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

internal data class ModelFieldErrors(val url:String?=null,val model:String?=null,val key:String?=null) {
    val valid get()=url==null && model==null && key==null
}
internal fun modelFieldErrors(url:String,model:String,key:String,existingUrl:String?,hasExistingKey:Boolean):ModelFieldErrors {
    val trimmed=url.trim()
    val uri=runCatching{URI(trimmed)}.getOrNull()
    val urlError=if(uri==null || !uri.scheme.equals("https",true) || uri.host.isNullOrBlank() ||
        uri.userInfo!=null || uri.query!=null || uri.fragment!=null || trimmed.any(Char::isISOControl))
        "请输入有效 HTTPS 地址，不含账号、查询参数或片段" else null
    val modelError=if(model.trim().isBlank() || model.any(Char::isISOControl)) "请输入有效模型名称" else null
    val keyError=when {
        key.any(Char::isISOControl) -> "密钥不能包含控制字符"
        key.isBlank() && (!hasExistingKey || existingUrl!=trimmed) -> "请填写此地址对应的 API 密钥"
        else -> null
    }
    return ModelFieldErrors(urlError,modelError,keyError)
}

@Composable
fun ModelSettings(context: Context, onChanged: () -> Unit) {
    val store = remember(context.applicationContext) { ModelConfigStore(context) }
    val scope = rememberCoroutineScope()
    var configured by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var existingUrl by remember { mutableStateOf<String?>(null) }
    var hasExistingKey by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    val errors=modelFieldErrors(url,model,key,existingUrl,hasExistingKey)
    // 演示构建会把模型参数编进包里（P31 修订）：那也算「已配置」，
    // 只是显示成内置，避免用户看到「未配置」以为不能用。
    val embedded = remember { ModelConfig.fromBuildConfig()?.takeIf { it.runtimeValid() } }
    LaunchedEffect(store) { configured = withContext(Dispatchers.IO) { store.load() != null } }
    CalmRow(
        "模型接入",
        when {
            configured -> "已保存配置 · 连通性需实际任务验证"
            embedded != null -> "内置演示配置 · 装完即可核对，可在这里覆盖"
            else -> "未配置 · 材料仅保存于本机"
        },
        onClick = {
            scope.launch {
                val old = withContext(Dispatchers.IO) { store.load() } ?: embedded
                existingUrl=old?.baseUrl
                hasExistingKey=!old?.apiKey.isNullOrBlank()
                showErrors=false
                url = old?.baseUrl.orEmpty()
                model = old?.model.orEmpty()
                key = ""
                notice = null
                open = true
            }
        }, leading = "⚙")
    if (!open) notice?.let { CalmMeta(it) }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) { open = false; key = "" } },
        title = { Text("模型接入设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                CalmMeta("仅向你指定的 HTTPS 模型服务发送经隐私检查的材料。密钥使用系统 Keystore 加密保存，下一次核对任务生效。")
                OutlinedTextField(url, { url = it }, label = { Text("HTTPS API 地址") },
                    placeholder = { Text("https://…/v1") }, isError=showErrors && errors.url!=null, supportingText={ if(showErrors) errors.url?.let { Text(it) } }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it }, label = { Text("模型名称") }, isError=showErrors && errors.model!=null, supportingText={ if(showErrors) errors.model?.let { Text(it) } },
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it }, label = { Text(if (configured || embedded != null) "新密钥（留空保留原密钥）" else "API 密钥") },
                    visualTransformation = PasswordVisualTransformation(), isError=showErrors && errors.key!=null, supportingText={ if(showErrors) errors.key?.let { Text(it) } }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                notice?.let { CalmMeta(it) }
                TextButton(enabled = !busy, onClick = {
                    showErrors=true
                    if(!errors.valid) return@TextButton
                    busy = true
                    scope.launch {
                        val message = withContext(Dispatchers.IO) {
                            runCatching {
                                val old = store.load() ?: embedded
                                val config = ModelConfig(
                                    url.trim(),
                                    key.trim().ifBlank { old?.apiKey.orEmpty() },
                                    model.trim(),
                                )
                                require(config.runtimeValid())
                                require(key.isNotBlank() || old?.baseUrl == config.baseUrl)
                                ModelProbe.probe(config)
                            }.getOrElse { "连接测试未完成，请检查地址、模型名与密钥。" }
                        }
                        busy = false
                        notice = message
                    }
                }) { Text("测试连接") }
                if (configured) TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { store.clear() }.isSuccess }
                        busy = false
                        if (ok) { configured = false; key = ""; open = false; notice = "已清除模型配置"; onChanged() }
                        else notice = "清除失败，请重试"
                    }
                }) { Text("清除已保存配置") }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                showErrors=true
                if(!errors.valid) return@TextButton
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val old = store.load() ?: embedded
                            val config = ModelConfig(url.trim(), key.trim().ifBlank { old?.apiKey.orEmpty() }, model.trim())
                            require(config.runtimeValid())
                            // A changed endpoint must not silently receive a key belonging to another provider.
                            require(key.isNotBlank() || old?.baseUrl == config.baseUrl)
                            store.save(config)
                        }.isSuccess
                    }
                    busy = false
                    if (result) {
                        configured = true; key = ""; open = false
                        notice = "已保存，返回材料清单即可核对未处理材料"
                        onChanged()
                    } else notice = "保存失败：检查 HTTPS 地址、模型名和密钥；更换地址需重新填写密钥"
                }
            }) { Text(if (busy) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { key = ""; open = false }) { Text("取消") } },
    )
}
