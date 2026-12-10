# Pixiv 艺术馆 Android v2.0（v2.0.2）

基于原 **Pixiv 批量收藏工具** 升级而来的 **Pixiv 艺术馆 v2.0**（当前源码版本 `2.0.2` / `versionCode 14`），采用 Jetpack Compose + Liquid Glass + Miuix 界面架构，保留原有独立包名 `com.openai.pixivbatchbookmark.wallpaper`（`minSdk 24`、`targetSdk 35`、`compileSdk 37`）、完整批量收藏队列与恢复引擎以及两张原内置壁纸。

## v2.0 核心特性

- **私人艺术馆首页与壁纸空间**：首屏沉浸壁纸展示、实时亮度/模糊/遮罩调节面板、壁纸环境动态取色、定时轮换（`JobScheduler`）与本地壁纸历史管理（右滑单删 / 左滑一键收藏 / 全量清空）。
- **我的收藏（插画 + 小说）**：瀑布流浏览个人公开/私密插画收藏与小说收藏，支持标签/个人收藏页链接筛选、已加载内搜索与排序、多图原图预览与直接取消收藏。
- **全站多模式搜索（壁纸 / 作者 / 小说）**：
  - 壁纸标签联想（支持 IME 组词防抖、90 秒短时缓存、回退提取）与多标签精确 AND / 自由词模糊搜索，竖屏高清优先排序；
  - 作者模糊搜索与 **作者主页**（展示全部静态插画与小说）；
  - 小说搜索、一键收藏与内置 **长文小说阅读器**（支持 Ruby 注音、章节标题、分页与插图标记格式化）。
- **快速批量收藏与恢复隔离**：保留原有的 `WebMessagePort` 任务隔离、`BatchGate` 生命周期代次校验、`RecoveryStore` 原子快照/待核验日志与文件租约机制，并支持将搜索发现的作品一键加入待收藏队列。
- **v2.0.2 交互与稳定性优化**：
  - 全面迁移 `OnBackPressedDispatcher` 返回键栈，修复多层级覆盖层与系统返回键冲突；
  - 修复 API 30+ 系统栏双重内边距，实现真正的 Edge-to-Edge 与原生批量页/登录页动态深浅主题同步；
  - 修复多图预览 `HorizontalPager` 与双指缩放手势冲突及原图状态按页独立追踪；
  - 缩略图与原图预览双级 LruCache 隔离，退出登录同步清理会话与 CSRF 缓存；
  - 跨目录壁纸写入安全回退，修复跨页取消收藏状态同步与设置页清空历史二次确认。

## 构建与本地测试

环境要求：JDK 17、Android SDK 37、Gradle 9.4.1（以及用于原有回归脚本的 Python 3 与 Node.js）。

```bash
# 运行全部 JVM 单元测试并构建 Debug 与 Preview（R8 压缩）APK
gradle :app:testDebugUnitTest :app:assembleDebug :app:assemblePreview

# 运行原有原生 Java 与 JS 批量队列回归测试（54 项检查）
python tests/run-tests.py
```

详细标签搜索协议与验收记录见 [docs/PIXIV-TAG-SEARCH.md](docs/PIXIV-TAG-SEARCH.md) 与 [docs/PIXIV-TAG-SEARCH-TESTS.md](docs/PIXIV-TAG-SEARCH-TESTS.md)。

## 使用说明

1. 开启系统 VPN / NekoBox TUN 模式，确保本应用未被分应用代理规则排除。
2. 在「设置 → Pixiv 账号」点击「登录 Pixiv」，仅在 Pixiv 官方页面登录；支持随时检查会话或一键清除本地登录与缓存。
3. 在「收藏」页可浏览个人插画与小说收藏，或进入全站搜索发现壁纸、作者与小说；确认后可将原图设为应用壁纸或加入批量收藏队列。
4. 在「批量」页可粘贴链接/ID 或导入 TXT，选择公开/私密模式后执行批量收藏或批量取消收藏，并支持导出结果与日志。
