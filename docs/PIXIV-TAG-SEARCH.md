# Pixiv 艺术馆 2.0.1 · 壁纸标签搜索接入

将 ZIP 内文件按原目录覆盖到 PixivArtGallery Android 2.0.1 源码根目录。后端入口位于现有的 PixivGalleryRepository，和收藏页共用 Pixiv 会话及图片缓存。现有 Compose 页面可以直接复用已创建的 repository。搜索和联想仅读取 Pixiv 数据。

## 1. 监听输入和显示建议

前端持续传入 TextFieldValue，使用 composition 判断输入法是否正在组词。注册一条长期收集的 Flow。后端收到新输入时取消旧请求，组词结束后等待 300 ms 再查询。相同输入的成功结果在内存缓存 90 秒。默认建议上限为 10，可在 1–20 之间调整。

```kotlin
val input = MutableStateFlow(PixivTagInput(""))
val suggestions = repository.observePixivTagSuggestions(input, limit = 10)
val selectedTags = MutableStateFlow<List<String>>(emptyList())

fun onTextChange(value: TextFieldValue) {
    input.value = PixivTagInput(value.text, composing = value.composition != null)
}

fun onTagSelected(item: PixivTagSuggestion) {
    selectedTags.update { (it + item.originalTag).distinct() }
}

fun onTagRemoved(originalTag: String) {
    selectedTags.update { tags -> tags.filterNot { it == originalTag } }
}
```

示例用到 androidx.compose.ui.text.input.TextFieldValue、kotlinx.coroutines.flow.MutableStateFlow 和 kotlinx.coroutines.flow.update。收集建议时，用状态里的 query 与当前输入去掉首尾空白的文字比对。组词期间隐藏下拉列表。选中建议后可以清空输入字段并同步发出空输入，已选标签保留在 selectedTags 中。支持最多 10 个不同标签。

| 状态 | 含义 |
| --- | --- |
| Idle(query) | 输入为空或输入法正在组词 |
| Loading(query) | 防抖或网络请求进行中 |
| Suggestions(query, items) | 显示 item.displayName ?: item.originalTag，点击后保存 item.originalTag |
| NoMatch(query) | Pixiv 响应中没有匹配标签 |
| Failed(query, failure) | 按 failure.kind 显示对应提示 |

手动重试或单次请求可调用 suspend fun suggestPixivTags(query, limit = 10)。对于输入联想优先使用 Flow 入口，因为它管理输入法状态、防抖和请求取消。

每条建议提供原始标签 originalTag、可空显示名 displayName 和来源 source。AUTOCOMPLETE 来自 Pixiv 的联想响应。ILLUSTRATION_SEARCH 来自 Pixiv 作品搜索响应中的标签。联想端点缺失或成功响应无法解析时，后端使用作品搜索作为回退。原始标签完全匹配优先，随后是前缀匹配和包含匹配。参与匹配的译名或罗马字均取自 Pixiv 响应。鉴权失败或限流时直接返回对应状态。

## 2. 提交壁纸搜索

在搜索按钮或已提交的输入法搜索事件里调用。再次提交时，取消上一条搜索 Job 并使用当前输入快照。

```kotlin
val result = repository.searchWallpapers(
    selectedTags = selectedTags.value,
    rawQuery = input.value.text
)
```

有选择时，作品必须包含所有选中标签。普通标签组成 Pixiv 的 AND 查询，并逐个检查完整原名。对于内含空格或搜索运算符的标签，后端使用可检索词获取候选，再用原始标签逐个验收。每个标签和自由输入最多 128 个 UTF-16 代码单元。无选中标签时，用原输入进行 Pixiv 模糊标签搜索。

每次最多读取 4 页 Pixiv 搜索结果，返回最多 20 个去重的静态插画。优先排序高分辨率竖屏作品。FULL 表示取满 20 个，EXHAUSTED 表示扫描到上游结果末尾，PAGE_LIMIT 表示达到本次页数上限。FAILED 可能附带之前已取得的候选，可同时展示该列表与失败提示。候选的 pageCount 和 bookmarked 可空，客户端可显示未知状态。

| failure.kind | 处理方式 |
| --- | --- |
| INVALID_INPUT | 提示修改关键词或标签数量 |
| NETWORK | 提示网络错误，允许手动重试 |
| LOGIN_REQUIRED | 打开既有 Pixiv 登录入口 |
| ACCESS_DENIED | 提示 Pixiv 拒绝访问 |
| RATE_LIMITED | 显示限流，按可选的 retryAfterSeconds 提醒何时可再试 |
| UPSTREAM / INVALID_RESPONSE | 提示 Pixiv 暂不可用或返回格式异常 |

## 3. 缩略图、多图预览和确认

复用原有的作品数据类型和预览入口。每个候选已有 artwork，可交给现有收藏页使用的同一作品预览组件。或者按下例接入自定义预览：

```kotlin
val work = candidate.artwork
val thumbnail = repository.loadImage(work.thumbUrl)
val pages = repository.fetchPages(work.id)
val page = pages.getOrNull(pagerPosition)

// 此处在预览 UI 中显示。
val preview = page?.let { repository.loadImage(it.previewUrl, preview = true) }

// 仅在用户确认“设为应用壁纸”后调用，再复用已有的壁纸刷新回调。
suspend fun onApplyConfirmed() {
    val selectedPage = page ?: return
    repository.applyAsWallpaper(work.id, selectedPage.index, work.title)
}
```

多图作品用列表下标切换画面，向后端提交 page.index。若 Pixiv 某页没有可用原图，已有预览逻辑会跳过该页，因此两者可能不同。按页预览和应用壁纸沿用已有登录校验。

用户确认将作品加入待收藏列表后，在主线程调用 MainActivity.stageWallpaperBookmark(work.id)。返回 true 后可跳转现有批量收藏页（GalleryAppState.selectedTab = 2）。待收藏队列保留已有内容并去重，用户可以在原页面选择公开或私密，检查队列并点击开始收藏。返回 false 表示当前活动不可用、批量任务或文件操作正忙、达到队列上限，或者该作品 ID 超出现有批量队列支持的 5–12 位范围。还可通过 candidate.artworkUrl 进入 Pixiv 作品页使用站内收藏。

账号切换时，沿用 GalleryApp 的 collectionReloadSignal 调用 repository.evictAll()。前端同时结束当前搜索和联想收集，清理已显示的结果后重新收集。搜索请求使用固定的 Pixiv HTTPS 主机并禁用自动重定向。会话和建议留在应用内，搜索与预览不会自动触发收藏或设置壁纸。

## 4. 构建与验收

使用项目现有的 JDK 17、Android SDK 37 和 Gradle 9.4.1 环境，从项目根目录运行：

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
python3 tests/run-tests.py
node tests/run-gallery-tests.cjs
```

验收记录见 PIXIV-TAG-SEARCH-TESTS.md。Pixiv 联网验收可在能访问 Pixiv 的设备上登录后，分别输入「夜」「の夜」、快速从「夜」换成「夜景」，再选择两个原始标签搜索。打开一幅多图作品，切换到后续页并确认应用壁纸，然后从批量收藏队列确认收藏。

协议参考：[Pixiv 搜索帮助](https://www.pixiv.help/hc/en-us/articles/235646387-I-would-like-to-know-how-to-search-for-content-on-pixiv)、[作品搜索响应结构](https://github.com/FreeNowOrg/PixivNow/blob/master/docs/pixiv-web-api.md)、[联想响应字段](https://git.lamgc.me/LamGC/ContentGrabbingJi/src/commit/210aa84ed531420f61fbd5af6de9c6a21ef18ab1/documents/interfaces/Pixiv%E6%90%9C%E7%B4%A2%E6%8E%A8%E8%8D%90%E5%80%99%E9%80%89%E6%8E%A5%E5%8F%A3.md)。
