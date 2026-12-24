<div align="center">

<img width="112" height="112" src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Legado999" />

<h1>Legado999</h1>

<p>A free and open-source reader built with Kotlin Multiplatform (Personal Fork)<br/>Running on Android, Desktop (Windows / macOS / Linux), and iOS</p>

<p>
  <a href="https://github.com/Gogeta999/legado999/releases"><img src="https://img.shields.io/badge/Releases-Download-8E75A8?style=flat-square" alt="Releases" /></a>
  <img src="https://img.shields.io/badge/Kotlin-Multiplatform-5C5A55?style=flat-square" alt="KMP" />
  <img src="https://img.shields.io/badge/Platform-Android%20%7C%20Desktop%20%7C%20iOS-5C5A55?style=flat-square" alt="Platforms" />
</p>

<p>
  <a href="README.md">中文</a> · <strong>English</strong>
</p>

<p>
  <a href="#interface">Interface</a> ·
  <a href="#personal-customizations">Customizations</a> ·
  <a href="#platforms">Platforms</a> ·
  <a href="#features">Features</a> ·
  <a href="#download--getting-started">Download</a> ·
  <a href="#mystery-gift">Mystery Gift</a> ·
  <a href="#url-import--api">API</a> ·
  <a href="#credits">Credits</a>
</p>

</div>

---

> [!NOTE]
> **Attribution & Notice**
>
> This repository is a personal customized build based on the third-party Kotlin Multiplatform fork [huajideshutiao/legado](https://github.com/huajideshutiao/legado), which originally derives from the upstream open-source project [gedoor/legado](https://github.com/gedoor/legado) (Legado 3.0). Full credit belongs to the original authors and upstream contributors.

## Interface

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-bookshelf.png" width="240" alt="Bookshelf" /><br /><sub>Bookshelf · Light</sub></td>
    <td align="center"><img src="docs/screenshots/02-home.png" width="240" alt="Home" /><br /><sub>Home · Rankings & Series</sub></td>
    <td align="center"><img src="docs/screenshots/03-book-info.png" width="240" alt="Book Info" /><br /><sub>Book Details</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04-reading.png" width="240" alt="Reader" /><br /><sub>Reader · Kami Preset</sub></td>
    <td align="center"><img src="docs/screenshots/05-dark.png" width="240" alt="Dark Home" /><br /><sub>Home · Dark Mode</sub></td>
    <td align="center"><img src="docs/screenshots/06-read-in-dark.png" width="240" alt="Dark Reader" /><br /><sub>Reader · Dark Mode</sub></td>
  </tr>
</table>
</div>

## Personal Customizations

- **AI Book Source Assistant**: Supports OpenAI-compatible APIs (presets for Gemini, OpenAI, DeepSeek, and custom endpoints with remote `/models` fetching), offering **5-stage URL-to-source generation**, **targeted edit mode**, and **deep debug-repair mode**—complete with live multi-page pagination & detail → TOC → content verification, SSE streaming with redacted diagnostics, per-run token usage, and an in-app floating background bubble.
- **Yohaku Design Language**: Warm paper light surfaces and warm charcoal dark surfaces, restrained Fuji purple accent (`#8E75A8` / `#B69FD1`), serif display hierarchy, and subtle 1dp hairline borders.
- **Built-in Reading Presets**: Ships with **Kami** as the default reading layout and **Yohaku 余白** as the secondary preset out of the box.
- **Refined Home, Bookshelf & Covers**: Automatic bookshelf grouping by content type (novel / manga / video / audio, etc.), aligned 16dp editorial grid, tabular serif rank numerals (`01`–`05`), and subtle hairline frames around book covers.
- **Standalone Build & Quality-of-Life Enhancements**: Independent package ID (`legado999.reader`), custom launcher icon, auto-disable & grouping for repeatedly failing search sources (with offline protection) plus login prompts, desktop/mobile User-Agent templates, Cloudflare verification session reuse, manga image loading & caching improvements, and locale switching fixes.

## Platforms

Built with Kotlin Multiplatform and Compose Multiplatform from a shared codebase:

| Platform | Status | Notes |
| :--- | :--- | :--- |
| **Android** | ✅ Primary | Full feature set, primary target |
| **Desktop (Windows / macOS / Linux)** | ✅ Available | Compose Multiplatform desktop app |
| **iOS** | 🟡 Usable | `iosApp`; currently unsigned builds only, feature parity follows Android |

> Note: An optional upstream HarmonyOS (OHOS) build option remains in the repository, but it is **not maintained** by Legado999 and no prebuilt packages are provided.

## Features

- **Custom Book Sources & AI Assistant**: Define your own rules for search, discovery, and login interactions, backed by built-in rule documentation and an AI source generator/repair assistant.
- **Multi-Media & Extension Ecosystem**: Beyond novels, supports manga reading, audiobooks & music playback (with synced word-by-word lyrics and desktop lyric overlay), video & TVBox sources, and Tachiyomi / Mihon / Aniyomi extension compatibility.
- **Flexible Bookshelf**: Switch freely between list and grid views with custom groups, content-type auto-grouping, and unread badges.
- **Subscriptions & Purification**: Subscribe to RSS feeds, clean up ads or unwanted text with replacement rules, and export annotations or bookmark share cards.
- **Local Reading & Multi-Format Import**: Read local `TXT`, `EPUB`, `PDF`, and local media/manga directory books via manual browsing or smart scanning.
- **Highly Customizable Reader**: Fine-tune fonts, colors, backgrounds, line/paragraph spacing, weight, simplified/traditional conversion, continuous cross-chapter TTS read-aloud, and page-turning animations (cover, simulation, slide, scroll).
- **Clean & Open Source**: Ad-free, continuously refined, and ships with no bundled content.

## Download & Getting Started

- **Downloads**: Grab Android and Desktop builds from [Releases](https://github.com/Gogeta999/legado999/releases).
- **Upstream Repositories**: [huajideshutiao/legado](https://github.com/huajideshutiao/legado) (KMP fork) · [gedoor/legado](https://github.com/gedoor/legado) (Original Legado 3.0)

> [!TIP]
> **New User?**
>
> Legado999 does not include any books or content by default—you will need to import book sources or local files. See the [official documentation](https://www.yuque.com/legado/wiki) or the built-in [Help Guide](/ui/src/commonMain/composeResources/files/web/help/md/appHelp.md) to get started.

## Mystery Gift

🎁 **[Open the Mystery Gift](https://gogeta999.github.io/legado999/gift/)** and select **一键导入** (One-click import). Review and confirm the book sources in Legado999.

You can also [download the book source JSON](https://gogeta999.github.io/legado999/gift/bookSourceGift.json) and import it manually.

## URL Import & API

- **Web API**: Accessible through the built-in Web Server; see [api.md](api.md).
- **One-Click Import Scheme**: `legado://import/{path}?src={url}`
- **Direct Read**: `legado://import/read?src={url}` (opens the reader immediately if already on the bookshelf, otherwise fetches details and opens the book page)

| `path` | Description |
| :--- | :--- |
| `bookSource` / `rssSource` | Book sources / RSS subscription sources |
| `replaceRule` / `textTocRule` / `dictRule` | Text replacement / local TXT TOC / dictionary rules |
| `httpTTS` | Online TTS engines |
| `theme` / `readConfig` | UI themes / reading layout presets |
| `addToBookshelf` / `read` | Add to bookshelf / open directly |

## Resources & Disclaimer

- [Disclaimer](https://gedoor.github.io/Disclaimer)
- [Book Source Rules Tutorial](https://mgz0227.github.io/The-tutorial-of-Legado/) · [Web Bookshelf](https://github.com/gedoor/legado_web_bookshelf) · [Web Source Editor](https://github.com/gedoor/legado_web_source_editor)

## Credits

- **[gedoor/legado](https://github.com/gedoor/legado)** — Original Legado 3.0 open-source project
- **[huajideshutiao/legado](https://github.com/huajideshutiao/legado)** — Kotlin Multiplatform fork that this repository is based on

<details>
<summary>Key third-party libraries</summary>

- `QuickJS-NG` (`:modules:quickjs`) — Cross-platform JavaScript engine
- `com.fleeksoft.ksoup:ksoup` — KMP HTML parser (with XPath support)
- `jershell/rjpath` (`:modules:rjpath`) — KMP JSONPath implementation
- `com.squareup.okhttp3:okhttp` & `io.ktor:ktor-*` — HTTP client and server
- `io.coil-kt.coil3:coil-compose` — Cross-platform image loading & manga decoding
- `androidx.room3:room3-*` — KMP local database
- `androidx.media3:media3-exoplayer` & `org.openani.mediamp:mediamp-mpv` — Audio & video playback on Android and Desktop
- `com.mikepenz:multiplatform-markdown-renderer` — Cross-platform Markdown rendering
- `com.darkrockstudios:epub4kmp-core` & `org.apache.pdfbox:pdfbox` — EPUB & PDF parsing
- `org.nanohttpd:nanohttpd` & `nanohttpd-websocket` — Built-in HTTP / WebSocket server
- `com.github.liuyueyi.quick-chinese-transfer` — Simplified–Traditional Chinese conversion

</details>
