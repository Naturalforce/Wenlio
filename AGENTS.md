# AGENTS.md — 叙乐（WebDAV 音乐播放器）

## 构建
- AGP 9.3.3 自带 Kotlin，**不要**再应用 `org.jetbrains.kotlin.android` 插件（会直接报错）
- 只应用 `com.android.application` + `org.jetbrains.kotlin.plugin.compose`
- 命令：`gradlew.bat assembleDebug`（有 configuration-cache，正常）
- 测试：`gradlew.bat testDebugUnitTest`

## WebDAV 路径约定（踩过的坑）
- `WebDavClient.urlFor(path)` = 账号路径 + `settings.rootPath` + `path`，**逐段手拼**，不要用 `HttpUrl.resolve()`
- `DavEntry.path` 永远是「相对音乐根」的路径
  - 浏览（rootPath 为空）看到 `Music`；选定后 rootPath=Music，`list("")` 返回 `Classic`（不带 Music）
- Nextcloud 的 href 是全编码绝对路径（`%2c`、`%ef%bc%8f`、多字节 UTF-8 小写百分号），
  必须整段 `URLDecoder` 后再比较；比较前缀要**逐段**比，不能字符串 startsWith
- 播放时 `TrackLocator.path` 已含音乐根，构造 `WebDavClient` 必须 `rootPath = ""`，否则 URL 重复拼接
- 相关单测：`DavPathsTest`、`DavRealHrefTest`、`DavUrlShapeTest`、`DavDuplicateRootTest`

## Media3
- 播放走 `MediaSessionService`（`PlaybackService`）+ `wdav://<trackId>` 自定义数据源
- `MediaSession.Callback.onAddMediaItems` 在 media3 1.11 返回类型是普通 List（不是 Future）
- 底部导航是自绘的 `Item()`（旧构建对 material3 `NavigationBarItem` 解析不稳定）

## 写文件注意
- 使用 PowerShell 批量改写 Kotlin 时，`ReadAllText`/`WriteAllLines` 处理中文易断行，优先用编辑工具逐段改
