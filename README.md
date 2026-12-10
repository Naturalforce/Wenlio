# 叙乐 · Wenlio

一个自托管的 **WebDAV 音乐播放器**（Android）。不依赖任何在线音乐服务：你的歌放在自己的服务器 / NAS / Nextcloud 上，App 负责扫描、索引、播放和下载。

Kotlin + Jetpack Compose + Media3(ExoPlayer)，包名 `com.xxxxlol.music`。

---

## 快速开始

1. 打开 App → 右上角进入**音源管理**，填 WebDAV 地址、账号、密码（支持 Nextcloud / 群晖 / 通用 WebDAV）。
2. 点「测试连接」，选音乐根目录（可多选文件夹）→「保存并扫描」。
3. 首页出现曲目后即可播放；下载/删除在曲目长按菜单里。
4. 歌词放在音频同目录、同名 `.lrc` 即可，也可以直接内嵌进音频标签。

---

## 特色功能

### 音乐库
- **多音源、单源多文件夹**：同时挂多个 WebDAV 账号，每个账号可以选多个音乐目录。
- **全量扫描 + 本地缓存**：扫描结果落在 SQLite，冷启动直接读缓存，不重复走网络。
- **多格式元数据解析**：MP3(ID3v2) / FLAC / MP4-M4A / WAV / OGG，标题、艺人、专辑、流派、年份、音轨号、码率、采样率一次读全。
- **本地 + 线上合并去重**：按「标题 + 艺人 + 专辑」严格判重，下载过的歌不会再冒出第二条；本地文件自动挂到远程条目上，播放直接命中本地。
- **流派中英归一**：`Progressive Rock` → `前卫摇滚`，覆盖流行 / 摇滚 / 金属 / 爵士 / 电子 / 华语等常见标签，中文界面不用看英文流派。
- **中文拼音排序 + A-Z 索引条**：英文在前、中文按拼音、其它字符在后；右侧字母条可直接跳转。
- **封面与主题色**：抽取内嵌封面存盘，再用封面主色生成播放页渐变背景。

### 播放
- **后台播放**：Media3 `MediaSessionService`，通知栏 / 锁屏 / 蓝牙线控全支持。
- **队列由 App 自己管**（不交给 ExoPlayer shuffle）：
  - 随机、列表循环都只在「当前来源」（全部歌曲 / 专辑 / 艺人 / 流派）内取歌；
  - 顺序播放也是「播一首、删一首」，队列永远只剩当前 + 未播；
  - 上一首 / 下一首、点列表中间任意一首，顺序都和界面显示一致。
- **进度记忆**：队列、当前曲目、精确到毫秒的位置、随机/循环开关、播放来源一起落盘；冷启动恢复现场但**不自动出声**。
- **播放缓存**：播过的歌顺手存一份（前台才补缓存，省流量），下次点开直接播本地；缓存上限 2GB，超了按最久未播淘汰。
- **省电取向**：打开 App 不常驻前台服务，真正点播才拉起；进度刷新只在前台播放时跑。

### 歌词
- **三级加载**：同名 `.lrc` / `.txt` → 音频内嵌歌词（ID3 USLT、FLAC LYRICS、MP4 ©lyr、WAV id3）→ 按同名规则去服务器兜底再拉一次。
- 支持标准 LRC 时间轴（`[mm:ss]`、`[mm:ss.xx]`、多时间标签、`offset`），也兼容纯文本歌词。
- 逐行高亮、自动滚动、可拖动浏览；暂停时保留当前高亮行。

### 下载
- **断点续传**：开放式 `Range: bytes=N-`，失败自动降级重试，`.part` 半成品不会被误当成品。
- **写入系统音乐库**：落到 `Music/wenlio/`，通过 MediaStore 导入（`IS_PENDING` 保护），其它播放器也能看到。
- **进度不再卡 99%**：网络阶段封顶 95%，写入音乐库 95%→99%，完成才 100%。
- **下载管理页**：暂停 / 继续 / 取消 / 清理已完成，批量下载、失败原因可见。
- **删除两档**：只删本地副本（服务器保留）或连服务器源文件一起删；删服务器会二次确认。

### 其它
- 搜索（歌名 / 歌手 / 专辑）、专辑 / 歌手 / 流派浏览、播放队列、长按曲目菜单。
- 新歌标记：重新扫描后新增的曲目带 NEW badge，直到下次刷新曲库。
- 边到边 + 沉浸式播放页、底部迷你播放栏、跑马灯标题，暗色主题跟随系统。

---

## 技术栈

| 层 | 选型 |
| --- | --- |
| UI | Jetpack Compose + Material 3（edge-to-edge） |
| 播放 | Media3 ExoPlayer + MediaSessionService |
| 网络 | OkHttp（WebDAV PROPFIND / Range 读取 / 断点上传下载） |
| 图片 | Coil 3 + AndroidX Palette |
| 持久化 | SQLite（曲库 / 封面 / locator）、JSON（播放状态）、SharedPreferences（设置） |
| 并发 | Kotlin Coroutines / Flow |

- 构建：AGP 9.3.3（内置 Kotlin）、Gradle 9.5.0、compileSdk 37、minSdk 28、JVM 17
- Release 开启 R8 收缩 + 资源压缩（APK ≈ 7 MB）

---

## 构建

```powershell
# Debug
.\gradlew.bat assembleDebug

# Release（输出 app/build/outputs/apk/release/wenlio-release.apk）
.\gradlew.bat assembleRelease
```

Release 签名从 `local.properties` 读取（该文件不进版本库）：

```properties
wenlio.release.storeFile=keys/release.jks
wenlio.release.storePassword=******
wenlio.release.keyAlias=******
wenlio.release.keyPassword=******
```

缺省时 release 不挂签名，仍可正常构建。

单元测试：

```powershell
.\gradlew.bat testDebugUnitTest
```

联网用例（`Dav*LiveTest`）通过环境变量 `DAV_URL` / `DAV_USER` / `DAV_PASS` 传参，未设置时自动跳过。

---

## 代码结构

```
app/src/main/java/com/xxxxlol/music/
├── MainActivity.kt              入口，前后台切换、调试广播
├── WenlioApp.kt                 Application（初始化 DB / 曲库）
├── data/
│   ├── WebDavClient.kt          PROPFIND 列目录、Basic 认证、Range 读取
│   ├── WebDavSource.kt          多音源配置
│   ├── LibraryRepository.kt     扫描、解析、去重、缓存、封面、歌词
│   ├── LibraryDb.kt / SQLiteSessionHolder.kt   曲库与封面持久化
│   ├── MetadataParser.kt        MP3 / FLAC / MP4 / WAV / OGG 标签解析
│   ├── EmbeddedLyrics.kt        内嵌歌词提取
│   ├── Lyrics.kt                LRC 解析
│   ├── DownloadManager.kt       断点续传下载 + MediaStore 导入
│   ├── AudioCache.kt            播放缓存（2GB LRU）
│   └── GenreMapper / GenreInferer / TrackKey / TrackLocator / Prefs
├── player/
│   ├── PlaybackService.kt       MediaSessionService
│   ├── PlayerHolder.kt          播放控制单例 + 自管队列 + 状态持久化
│   ├── PlaybackStateStore.kt    播放状态落盘（队列/位置/开关）
│   ├── PlaybackCacheManager.kt  播放后补缓存
│   ├── WebDavDataSource.kt      wdav:// 鉴权数据源
│   └── ArtworkPalette.kt        封面主色
└── ui/
    ├── WenlioApp.kt             主框架、导航、弹层、播放栏
    ├── Common.kt                共用组件（列表行、封面、进度卡、格式化）
    ├── MiniPlayer.kt            底部播放栏
    ├── screens/                 首页 / 浏览 / 详情 / 搜索 / 播放页 / 歌词 / 音源
    ├── DownloadsActivityScreen.kt / SelectionActivityScreen.kt  独立页面
    └── theme/                   颜色与主题
```

---

## 说明

- 定位是**自用播放器**：不做账号体系、不做云端同步，所有数据留在本机，WebDAV 凭据只存本地设置。
- 只支持竖屏；纯手写 Compose，没有引入第三方播放器壳。
- 目前歌词只支持 LRC 与纯文本，不做逐字歌词。
