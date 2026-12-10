package com.xxxxlol.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xxxxlol.music.data.WebDavSource
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.theme.WenlioTheme

/**
 * 音源管理：支持多个 WebDAV 源，每个源可选择多个音乐文件夹。
 */
@Composable
fun SourcesScreen(
    sources: List<WebDavSource>,
    scanning: Boolean,
    librarySize: Int,
    lastScanAt: Long,
    onBack: () -> Unit,
    onSave: (List<WebDavSource>) -> Unit,
    onScan: () -> Unit,
    onTest: (WebDavSource, (Boolean, String) -> Unit) -> Unit,
    onBrowse: (WebDavSource, String, (Boolean, List<String>, String) -> Unit) -> Unit,
    /** 上传本地文件到指定源的指定文件夹；返回提示文案 */
    onUpload: (WebDavSource, String, android.net.Uri) -> Unit = { _, _, _ -> },
) {
    val draft = remember(sources) { mutableStateListOf(*sources.toTypedArray()) }
    var editing by remember { mutableStateOf<WebDavSource?>(null) }

    // SAF 选文件：记录当前要传到哪个源/文件夹
    var uploadTarget by remember { mutableStateOf<Pair<WebDavSource, String>?>(null) }
    val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = uploadTarget
        uploadTarget = null
        if (uri != null && target != null) {
            onUpload(target.first, target.second, uri)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // 顶部
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.Close, "关闭") }
            Column(Modifier.weight(1f)) {
                Text("音源管理", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${draft.size} 个源 · ${draft.sumOf { it.folders.size }} 个文件夹 · $librarySize 首",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = { onSave(draft.toList()); onScan() },
                enabled = !scanning,
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (scanning) "扫描中…" else "保存并扫描")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(draft, key = { it.id }) { source ->
                SourceCard(
                    source = source,
                    onEdit = { editing = source },
                    onDelete = {
                        draft.remove(source)
                        onSave(draft.toList())
                    },
                    onUploadTo = { src, folder ->
                        // 记住目标，弹出 SAF 选文件
                        uploadTarget = src to folder
                        pickFile.launch(arrayOf("audio/*"))
                    },
                )
            }
            item {
                Surface(
                    onClick = {
                        editing = WebDavSource(folders = listOf(""))
                    },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("添加 WebDAV 源", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                Text(
                    "提示：每个源可以选多个文件夹，曲库会合并去重；重新扫描会保留播放队列与封面缓存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                )
            }
        }
    }

    editing?.let { source ->
        SourceEditorDialog(
            initial = source,
            isNew = draft.none { it.id == source.id },
            onDismiss = { editing = null },
            onSave = { edited ->
                val idx = draft.indexOfFirst { it.id == edited.id }
                if (idx >= 0) draft[idx] = edited else draft.add(edited)
                editing = null
                onSave(draft.toList())
            },
            onTest = onTest,
            onBrowse = onBrowse,
        )
    }
}

@Composable
private fun SourceCard(
    source: WebDavSource,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onUploadTo: (WebDavSource, String) -> Unit = { _, _ -> },
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Router, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(source.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        source.serverUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onEdit) { Icon(Icons.Rounded.FolderOpen, "编辑") }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, "删除", tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("用户：${source.username.ifBlank { "（无）" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            source.folders.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Folder, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        source.folderLabel(f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // 向该文件夹上传本地音频文件（SAF 选择）
                    IconButton(
                        onClick = { onUploadTo(source, f) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            Icons.Rounded.UploadFile,
                            "上传到 ${source.folderLabel(f)}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceEditorDialog(
    initial: WebDavSource,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (WebDavSource) -> Unit,
    onTest: (WebDavSource, (Boolean, String) -> Unit) -> Unit,
    onBrowse: (WebDavSource, String, (Boolean, List<String>, String) -> Unit) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var url by remember { mutableStateOf(initial.serverUrl) }
    var user by remember { mutableStateOf(initial.username) }
    var pass by remember { mutableStateOf(initial.password) }
    var folders by remember { mutableStateOf(initial.folders) }
    var showPass by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var browsePath by remember { mutableStateOf<String?>(null) }
    var browseItems by remember { mutableStateOf<List<String>>(emptyList()) }
    var browseLoading by remember { mutableStateOf(false) }
    var browseError by remember { mutableStateOf("") }

    fun current() = WebDavSource(
        id = initial.id,
        name = name.trim(),
        serverUrl = normalizeUrl(url),
        username = user.trim(),
        password = pass,
        folders = folders.ifEmpty { listOf("") },
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 720.dp),
        ) {
            Column(Modifier.padding(22.dp).verticalScroll(rememberScrollState()).imePadding()) {
                Text(
                    if (isNew) "添加 WebDAV 源" else "编辑音源",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "支持 Nextcloud、群晖、坚果云、Alist、nginx WebDAV 等",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; testResult = null },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://example.com/remote.php/dav/files/user") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it; testResult = null },
                        label = { Text("用户名") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Person, null, Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it; testResult = null },
                    label = { Text("密码") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp)) },
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showPass = !showPass }) { Text(if (showPass) "隐藏" else "显示") }
                    },
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("备注名称（可选）") },
                    placeholder = { Text("例如：家里 NAS") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(18.dp))
                Text("音乐文件夹", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "可以添加多个；留空表示服务器根目录",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))

                folders.forEachIndexed { index, folder ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                        Icon(Icons.Rounded.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (folder.isBlank()) "/ （根目录）" else "/$folder",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(onClick = { folders = folders.filterIndexed { i, _ -> i != index }.ifEmpty { listOf("") } }) {
                            Icon(Icons.Rounded.Close, "移除", Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            browsePath = ""
                            browseLoading = true
                            browseError = ""
                            onBrowse(current(), "") { ok, list, err ->
                                browseLoading = false
                                if (ok) browseItems = list else browseError = err
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("浏览文件夹")
                    }
                    OutlinedButton(
                        onClick = { folders = (folders + "").distinct() },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("手动添加")
                    }
                }

                if (browsePath != null) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "/" + (browsePath ?: ""),
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!browsePath.isNullOrBlank()) {
                                    TextButton(onClick = {
                                        val p = browsePath ?: ""
                                        val parent = p.substringBeforeLast('/', "")
                                        browseLoading = true
                                        browsePath = parent
                                        onBrowse(current(), parent) { ok, list, err ->
                                            browseLoading = false
                                            if (ok) browseItems = list else browseError = err
                                        }
                                    }) { Text("上一级") }
                                }
                                TextButton(onClick = {
                                    val p = browsePath.orEmpty()
                                    folders = (folders + p).distinct()
                                    browsePath = null
                                }) { Text("选此目录") }
                            }
                            if (browseLoading) {
                                CircularProgressIndicator(Modifier.size(20.dp).align(Alignment.CenterHorizontally), strokeWidth = 2.dp)
                            } else if (browseError.isNotBlank()) {
                                Text(browseError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            } else if (browseItems.isEmpty()) {
                                Text("没有子文件夹", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                                    browseItems.forEach { sub ->
                                        val label = sub.removePrefix(browsePath.orEmpty()).trim('/')
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                                            Spacer(Modifier.width(8.dp))
                                            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            TextButton(onClick = {
                                                browseLoading = true
                                                browsePath = sub
                                                onBrowse(current(), sub) { ok, list, err ->
                                                    browseLoading = false
                                                    if (ok) browseItems = list else browseError = err
                                                }
                                            }) { Text("进入") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                testResult?.let { (ok, msg) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            null,
                            tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            testing = true
                            onTest(current()) { ok, msg ->
                                testing = false
                                testResult = ok to msg
                            }
                        },
                        enabled = !testing && url.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("测试连接")
                        }
                    }
                    Button(
                        onClick = { onSave(current()) },
                        enabled = url.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text("保存") }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("取消")
                }
            }
        }
    }
}

private fun normalizeUrl(raw: String): String {
    var u = raw.trim()
    if (u.isEmpty()) return u
    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
    return u.trimEnd('/')
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "SourcesScreen", showBackground = true, heightDp = 600)
@Composable
private fun PreviewSourcesScreen() {
    WenlioTheme {
        SourcesScreen(
            sources = PreviewData.sources,
            scanning = false,
            librarySize = 179,
            lastScanAt = 0L,
            onBack = {},
            onSave = {},
            onScan = {},
            onTest = { _, _ -> },
            onBrowse = { _, _, _ -> },
        )
    }
}
