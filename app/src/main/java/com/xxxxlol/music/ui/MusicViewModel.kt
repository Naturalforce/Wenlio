package com.xxxxlol.music.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.Network
import com.xxxxlol.music.data.ScanProgress
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSource
import com.xxxxlol.music.player.PlayerHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val library: MusicLibrary = MusicLibrary.EMPTY,
    val sources: List<WebDavSource> = emptyList(),
    /** 音源是否已经读取过（区分「还在加载」和「真的没有」） */
    val sourcesLoaded: Boolean = false,
    val scanning: Boolean = false,
    val scanProgress: ScanProgress? = null,
    val error: String? = null,
    val toast: String? = null,
    val newTrackIds: Set<String> = emptySet(),
)

class MusicViewModel : ViewModel() {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refreshFromHolder()
        // 曲库可能在 Application 里异步加载，加载完再同步一次
        viewModelScope.launch {
            PlayerHolder.libraryLoaded.collect {
                if (it > 0L) refreshFromHolder()
            }
        }
    }

    /**
     * 从全局 PlayerHolder 同步曲库与音源。
     * Activity 重建或应用重启后都会调用，保证 UI 不丢数据。
     */
    fun refreshFromHolder() {
        val ctx = PlayerHolder.appContext ?: return
        val cached = PlayerHolder.library
        _state.value = _state.value.copy(
            library = cached ?: MusicLibrary.EMPTY,
        )
        // 音源列表可能要读 SharedPreferences（迁移旧配置），放后台
        viewModelScope.launch {
            val sources = (cached?.sources?.takeIf { it.isNotEmpty() }
                ?: withContext(Dispatchers.IO) {
                    runCatching { WebDavSource.migrateLegacy(ctx) }.getOrDefault(emptyList())
                })
            _state.value = _state.value.copy(
                sources = sources.ifEmpty { _state.value.sources },
                sourcesLoaded = true,
            )
        }
    }

    fun toast(message: String) { _state.value = _state.value.copy(toast = message) }
    fun clearToast() { _state.value = _state.value.copy(toast = null) }
    fun clearError() { _state.value = _state.value.copy(error = null) }
    fun clearNewBadges() { _state.value = _state.value.copy(newTrackIds = emptySet()) }

    fun testConnection(source: WebDavSource, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = WebDavClient(source.toSettings(), Network.httpClient)
                    val count = client.test()
                    "连接成功 · 当前目录下有 $count 个条目"
                }
            }
            onResult(result.isSuccess, result.getOrElse { it.message ?: "连接失败" })
        }
    }

    /**
     * 上传本地文件到指定源的指定文件夹。
     * 成功后提示用户刷新曲库，不自动扫描（避免打断当前播放）。
     */
    fun uploadFile(
        context: Context,
        source: WebDavSource,
        folder: String,
        uri: android.net.Uri,
    ) {
        _state.value = _state.value.copy(toast = "正在上传…")
        viewModelScope.launch {
            val result = LibraryRepository.uploadFile(
                context = context,
                source = source,
                folder = folder,
                uri = uri,
                client = Network.httpClient,
            )
            _state.value = _state.value.copy(
                toast = result.fold(
                    onSuccess = { "上传完成，可在设置里刷新曲库" },
                    onFailure = { "上传失败：${it.message ?: "未知错误"}" },
                ),
            )
        }
    }

    fun browseFolders(source: WebDavSource, path: String, onResult: (Boolean, List<String>, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // 浏览时按「账号根」列出：只返回目录名，逐级相对根目录
                    val settings = source.toSettings().copy(rootPath = "")
                    val dav = WebDavClient(settings, Network.httpClient)
                    val base = path.trim().trim('/')
                    dav.list(base)
                        .filter { it.isDirectory }
                        .map { entry ->
                            val name = entry.name.ifBlank { entry.path.substringAfterLast('/') }
                            if (base.isEmpty()) name else "$base/$name"
                        }
                        .filter { it.isNotBlank() }
                        .sortedWith(com.xxxxlol.music.util.ChineseTextOrder.comparator())
                }
            }
            onResult(result.isSuccess, result.getOrDefault(emptyList()), result.exceptionOrNull()?.message ?: "")
        }
    }

    fun setSources(context: android.content.Context, sources: List<WebDavSource>) {
        WebDavSource.saveAll(context, sources)
        _state.value = _state.value.copy(sources = sources)
    }

    fun scan(context: android.content.Context, sources: List<WebDavSource> = _state.value.sources) {
        if (_state.value.scanning) return
        if (sources.isEmpty()) {
            _state.value = _state.value.copy(error = "请先添加至少一个 WebDAV 音源")
            return
        }
        WebDavSource.saveAll(context, sources)
        val previousIds = _state.value.library.tracks.map { it.id }.toSet()
        _state.value = _state.value.copy(
            scanning = true,
            sources = sources,
            scanProgress = ScanProgress(ScanProgress.Phase.LISTING, message = "正在连接…"),
            error = null,
        )
        viewModelScope.launch {
            val result = runCatching {
                LibraryRepository.scan(context, sources, Network.httpClient) { progress ->
                    _state.value = _state.value.copy(scanProgress = progress)
                }
            }
            result.onSuccess { library ->
                // scan 内部已与本机音乐比对去重（优先保留线上源信息），这里直接用
                PlayerHolder.library = library
                val newIds = library.tracks.map { it.id }.toSet() - previousIds
                _state.value = _state.value.copy(
                    library = library,
                    sources = sources,
                    scanning = false,
                    scanProgress = null,
                    newTrackIds = if (previousIds.isEmpty()) emptySet() else newIds,
                    toast = when {
                        previousIds.isEmpty() -> "曲库已建立 · ${library.tracks.size} 首"
                        newIds.isEmpty() -> "已是最新 · ${library.tracks.size} 首"
                        else -> "发现 ${newIds.size} 首新歌 · 共 ${library.tracks.size} 首"
                    },
                )

            }.onFailure { e ->
                _state.value = _state.value.copy(
                    scanning = false,
                    scanProgress = null,
                    error = e.message ?: "扫描失败",
                )
            }
        }
    }

    fun play(context: android.content.Context, tracks: List<Track>, index: Int, name: String) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            PlayerHolder.connect(context)
            PlayerHolder.playQueue(tracks, index, name)
        }
    }

    fun playAll(context: android.content.Context, tracks: List<Track>, name: String) {
        play(context, tracks, 0, name)
    }

    fun shuffle(context: android.content.Context, tracks: List<Track>, name: String) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            PlayerHolder.connect(context)
            // 自己洗牌 + 播一首删一首：不再依赖 ExoPlayer 的 shuffle，
            // 队列顺序就是真实顺序，下一首永远可用。
            PlayerHolder.playShuffled(tracks, name)
        }
    }

    fun shuffleAll(context: android.content.Context) {
        shuffle(context, _state.value.library.tracks, "全部歌曲")
    }
}
