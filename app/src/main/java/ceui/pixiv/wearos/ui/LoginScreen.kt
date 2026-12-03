package ceui.pixiv.wearos.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.Text
import ceui.lisa.activities.Shaft
import ceui.lisa.utils.Local
import ceui.pixiv.api.model.AccountResponse
import ceui.pixiv.login.PixivLogin
import ceui.pixiv.login.PixivOAuthResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 登录页 —— Refresh Token 直登 + 浏览器 OAuth 两个入口，全部官方 M3 组件。
 *
 * <p>登录链路没有重写：还是 [PixivLogin.refreshTokenForLogin] → [Local.persistLoggedInUser]，
 * 也就是旧登录页那条（token 自动刷新、账号表落库、埋点全在里面）。
 */
@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onCancel: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val submit: () -> Unit = {
        val raw = token.trim()
        if (raw.isEmpty()) {
            message = "请先填入 Refresh Token"
        } else if (!busy) {
            busy = true
            message = "登录中…"
            scope.launch {
                try {
                    when (val result = PixivLogin.refreshTokenForLogin(raw)) {
                        is PixivOAuthResult.Success -> {
                            val gson = Shaft.sGson ?: com.google.gson.Gson()
                            val model = runCatching {
                                gson.fromJson(result.rawBody, AccountResponse::class.java)
                            }.getOrNull()
                            if (model?.user == null) {
                                message = "登录失败：返回数据里没有用户信息"
                            } else {
                                withContext(Dispatchers.IO) {
                                    Local.persistLoggedInUser(model)
                                }
                                message = null
                                onLoggedIn()
                            }
                        }

                        is PixivOAuthResult.Failure -> {
                            message = "登录失败：Refresh Token 无效或已过期"
                        }

                        else -> {
                            message = "登录失败：未知结果"
                        }
                    }
                } catch (t: Throwable) {
                    message = "登录失败：" + (t.message ?: t.javaClass.simpleName)
                }
                busy = false
            }
        }
    }

    AppScaffold {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Pixiv Shaft",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "粘贴 Refresh Token 登录",
                style = MaterialTheme.typography.bodyExtraSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            WatchTextField(
                value = token,
                onValueChange = { token = it },
                placeholder = "Refresh Token",
                onSubmit = submit,
            )

            Button(onClick = submit, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "登录中…" else "登录")
            }

            OutlinedButton(
                onClick = {
                    val url = runCatching { PixivLogin.startLoginUrl() }.getOrNull()
                    if (url.isNullOrEmpty()) {
                        message = "无法生成登录地址"
                    } else {
                        val opened = runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }.isSuccess
                        if (!opened) {
                            message = "这台设备没有可用浏览器"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("浏览器登录")
            }

            if (onCancel != null) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("取消返回")
                }
            }
            message?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
