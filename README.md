<div align="center">

<img width="112" height="112" src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Legado999" />

<h1>Legado999</h1>

<p>基于 Kotlin Multiplatform 的自由开源阅读应用（个人修改版）<br/>支持 Android、桌面端（Windows / macOS / Linux）与 iOS</p>

<p>
  <a href="https://github.com/Gogeta999/legado999/releases"><img src="https://img.shields.io/badge/Releases-Download-8E75A8?style=flat-square" alt="Releases" /></a>
  <img src="https://img.shields.io/badge/Kotlin-Multiplatform-5C5A55?style=flat-square" alt="KMP" />
  <img src="https://img.shields.io/badge/Platform-Android%20%7C%20Desktop%20%7C%20iOS-5C5A55?style=flat-square" alt="Platforms" />
</p>

<p>
  <strong>中文</strong> · <a href="English.md">English</a>
</p>

<p>
  <a href="#界面预览">界面预览</a> ·
  <a href="#个人定制项">定制特性</a> ·
  <a href="#支持平台">支持平台</a> ·
  <a href="#主要功能">主要功能</a> ·
  <a href="#下载与上手">下载</a> ·
  <a href="#神秘礼物">神秘礼物</a> ·
  <a href="#url-导入与-api">API</a> ·
  <a href="#致谢">致谢</a>
</p>

</div>

---

> [!NOTE]
> **来源与声明**
>
> 本仓库为个人自用修改版，基于第三方 Kotlin Multiplatform 分支 [huajideshutiao/legado](https://github.com/huajideshutiao/legado) 进行二次定制与界面精修；最原始的开源项目与核心设计归功于 [gedoor/legado](https://github.com/gedoor/legado)（阅读 3.0）。在此向所有上游原作者与贡献者致谢。

## 界面预览

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-bookshelf.png" width="240" alt="书架" /><br /><sub>书架 · 暖纸浅色</sub></td>
    <td align="center"><img src="docs/screenshots/02-home.png" width="240" alt="主页" /><br /><sub>主页 · 榜单与连载</sub></td>
    <td align="center"><img src="docs/screenshots/03-book-info.png" width="240" alt="书籍详情" /><br /><sub>书籍详情</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04-reading.png" width="240" alt="沉浸阅读" /><br /><sub>沉浸阅读 · Kami 排版</sub></td>
    <td align="center"><img src="docs/screenshots/05-dark.png" width="240" alt="深色主页" /><br /><sub>主页 · 深色暖炭</sub></td>
    <td align="center"><img src="docs/screenshots/06-read-in-dark.png" width="240" alt="深色阅读" /><br /><sub>沉浸阅读 · 深色</sub></td>
  </tr>
</table>
</div>

## 个人定制项

- **AI 书源助手**：支持 OpenAI 兼容接口（内置 Gemini、OpenAI、DeepSeek 预设及自定义转发，支持远端 `/models` 拉取），提供**按网址 5 阶段生成书源**、**编辑页定向修改**与**调试页深度排障**三档模式；支持多页翻页与「详情 → 目录 → 正文」真实验证、SSE 流式传输与脱敏诊断、单次 Token 统计，以及全端统一的 App 内后台悬浮气泡。
- **Yohaku（余白）视觉体系**：暖纸底色与暖炭深色自动反转、藤紫（Fuji `#8E75A8` / `#B69FD1`）克制主色点缀、衬线标题层级与 1dp 发丝边框。
- **内置阅读排版预设**：默认首位为 **Kami** 排版样式，第二位为纯正 **Yohaku 余白** 阅读样式，开箱即读。
- **首页、书架与封面细节**：新增书架按内容类型自动分组（小说 / 漫画 / 视频 / 音频等）、统一的左对齐视觉基线、衬线等宽榜单序号（`01`–`05`）、封面发丝细边，避免浅色封面与纸面融合。
- **独立构建与体验增强**：独立包名（`legado999.reader`）、自定义应用图标、搜索连续失败自动禁用加分组（带断网保护）与登录提示、桌面/移动端 User-Agent 模板、Cloudflare 验证会话复用、漫画图片加载与缓存优化、语言切换修复。

## 支持平台

基于 Kotlin Multiplatform 与 Compose Multiplatform，同一套代码覆盖多端：

| 平台 | 状态 | 说明 |
| :--- | :--- | :--- |
| **Android** | ✅ 主力平台 | 功能最完整，日常优先适配 |
| **桌面端（Windows / macOS / Linux）** | ✅ 可用 | Compose Multiplatform 桌面客户端 |
| **iOS** | 🟡 基本可用 | `iosApp`，目前仅提供未签名构建，功能以 Android 为准 |

> 注：仓库保留了来自上游的可选鸿蒙（HarmonyOS / OHOS）构建选项，但 **Legado999 不维护该平台**，也不提供预构建安装包。

## 主要功能

- **自定义书源与 AI 辅助写源**：自由配置规则抓取网页数据，支持搜索、发现与登录交互；软件内置规则说明及 AI 书源生成/修复助手。
- **全媒介与扩展生态**：除网文外，支持漫画阅读、有声书与音频播放（含沉浸逐字歌词与桌面歌词浮窗）、视频与 TVBox 影视源，以及兼容 Tachiyomi / Mihon / Aniyomi 插件源。
- **多形态书架**：列表书架与网格书架自由切换，支持自定义分组、按内容类型自动分组与未读标记。
- **订阅与净化**：支持 RSS / 订阅源内容聚合；强大的正文替换净化、划线批注与书签分享卡片导出。
- **本地阅读与多格式导入**：支持本地 `TXT`、`EPUB`、`PDF` 及本地音视频/漫画目录书手动导入与智能扫描。
- **高度可定制阅读器**：自由调节字体、配色、背景、行距、段距、字重、简繁转换与朗读跨章续读，提供覆盖、仿真、滑动、滚动等多种翻页模式。
- **纯净开源**：持续优化，无广告、不内置内容。

## 下载与上手

- **安装包下载**：前往 [Releases](https://github.com/Gogeta999/legado999/releases) 获取 Android 与桌面端构建。
- **上游仓库**：[huajideshutiao/legado](https://github.com/huajideshutiao/legado)（KMP 分支） · [gedoor/legado](https://github.com/gedoor/legado)（原版阅读 3.0）

> [!TIP]
> **新用户提示**
>
> 本软件本身不提供任何书籍内容，需要手动导入书源或本地电子书。常见用法与写源指南可查阅 [官方帮助文档](https://www.yuque.com/legado/wiki) 或内置 [帮助文档](/ui/src/commonMain/composeResources/files/web/help/md/appHelp.md)。

## 神秘礼物

🎁 **[打开神秘礼物](https://gogeta999.github.io/legado999/gift/)**，点击「一键导入」，在 Legado999 中预览并确认书源。

也可以 [下载书源 JSON](https://gogeta999.github.io/legado999/gift/bookSourceGift.json) 手动导入。

## URL 导入与 API

- **Web API**：支持通过内置 Web 服务调用，详见 [api.md](api.md)。
- **一键导入 URL Scheme**：`legado://import/{path}?src={url}`
- **直达阅读**：`legado://import/read?src={url}`（已在书架则直接打开阅读，否则抓取详情后进入书籍详情页）

| `path` | 含义 |
| :--- | :--- |
| `bookSource` / `rssSource` | 书源 / 订阅源 |
| `replaceRule` / `textTocRule` / `dictRule` | 替换净化 / 本地 TXT 目录规则 / 字典规则 |
| `httpTTS` | 在线朗读引擎 |
| `theme` / `readConfig` | 主题 / 阅读排版配置 |
| `addToBookshelf` / `read` | 添加到书架 / 直接阅读 |

## 相关资源与免责声明

- [免责声明](https://gedoor.github.io/Disclaimer)
- [书源编写教程](https://mgz0227.github.io/The-tutorial-of-Legado/) · [Web 端书架](https://github.com/gedoor/legado_web_bookshelf) · [Web 端源编辑](https://github.com/gedoor/legado_web_source_editor)

## 致谢

- **[gedoor/legado](https://github.com/gedoor/legado)** — 最原始的开源阅读（Legado 3.0）项目
- **[huajideshutiao/legado](https://github.com/huajideshutiao/legado)** — 本仓库基于的 Kotlin Multiplatform 分支

<details>
<summary>查看使用的主要开源库</summary>

- `QuickJS-NG`（`:modules:quickjs`） — 跨平台 JavaScript 引擎
- `com.fleeksoft.ksoup:ksoup` — KMP HTML 解析器（含 XPath 支持）
- `jershell/rjpath`（`:modules:rjpath`） — KMP JSONPath 实现
- `com.squareup.okhttp3:okhttp` & `io.ktor:ktor-*` — HTTP 客户端与服务端
- `io.coil-kt.coil3:coil-compose` — 跨平台图片加载与漫画解码
- `androidx.room3:room3-*` — KMP 本地数据库
- `androidx.media3:media3-exoplayer` & `org.openani.mediamp:mediamp-mpv` — Android 与桌面端音视频播放
- `com.mikepenz:multiplatform-markdown-renderer` — 跨平台 Markdown 渲染
- `com.darkrockstudios:epub4kmp-core` & `org.apache.pdfbox:pdfbox` — EPUB 与 PDF 文档解析
- `org.nanohttpd:nanohttpd` & `nanohttpd-websocket` — 内置 HTTP / WebSocket 服务
- `com.github.liuyueyi.quick-chinese-transfer` — 简繁转换

</details>
