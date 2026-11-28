package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 搜索页 —— 输入框 + 官方 [CompactButton] + 结果列表。
 *
 * <p>「以图搜图」也收在这里：它本质就是「拿一张图去搜」，和关键词搜索是同一个心智模型，
 * 放在首页环形菜单里只会多一个没人知道是干嘛的按钮（上一版就是这样）。
 */
@Composable
fun SearchScreen(
    onOpenDetail: (Illust) -> Unit,
    onReverseSearch: () -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val scope = rememberCoroutineScope()

    var keyword by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Illust>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val submit: () -> Unit = {
        val word = keyword.trim()
        if (word.isNotEmpty() && !busy) {
            busy = true
            message = null
            scope.launch {
                try {
                    val list = Client.appApi.searchIllustManga(
                        word = word,
                        sort = "date_desc",
                        search_target = "partial_match_for_tags",
                        merge_plain_keyword_results = true,
                        include_translated_tag_results = true,
                    ).illusts.distinctBy { it.id }
                    results = list
                    if (list.isEmpty()) {
                        message = "没有找到作品"
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    message = "搜索失败：" + (t.message ?: t.javaClass.simpleName)
                }
                busy = false
            }
        }
    }

    AppScaffold {
        ScreenScaffold(scrollState = listState, edgeButton = {}) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
            ) {
                item {
                    WatchTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = "标签 / 作品名",
                        onSubmit = submit,
                    )
                }

                item {
                    ButtonGroup(modifier = Modifier.fillMaxWidth()) {
                        CompactButton(
                            onClick = submit,
                            icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        ) {
                            Text(text = "搜索", maxLines = 1)
                        }
                        CompactButton(onClick = onReverseSearch) {
                            Text(text = "以图搜图", maxLines = 1)
                        }
                    }
                }

                if (busy) {
                    item { StatusText("搜索中…") }
                }
                message?.let { text ->
                    item { StatusText(text) }
                }

                items(results, key = { it.id }) { illust ->
                    IllustCard(illust = illust, onClick = { onOpenDetail(illust) })
                }

                item {
                    CompactButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.Close, contentDescription = null) },
                        label = { Text("返回") },
                    )
                }
            }
        }
    }
}
