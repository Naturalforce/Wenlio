package com.xxxxlol.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xxxxlol.music.data.GenreGroup
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.ui.AlbumTile
import com.xxxxlol.music.ui.AsyncArtwork
import com.xxxxlol.music.ui.EmptyState
import com.xxxxlol.music.ui.ScrollToTopButton
import com.xxxxlol.music.ui.rememberSavedListState
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.theme.WenlioTheme
import java.io.File

/** 专辑网格 */
@Composable
fun AlbumsScreen(
    library: MusicLibrary,
    artworkResolver: (String) -> File?,
    onOpenAlbum: (String) -> Unit,
    state: androidx.compose.foundation.lazy.grid.LazyGridState? = null,
) {
    if (library.albums.isEmpty()) {
        EmptyState(Icons.Rounded.Album, "没有专辑", "刷新曲库后，专辑会按元数据自动归档。")
        return
    }
    // 滚动状态可由上层传入（进详情页后仍保留）；没传就自己持有
    val gridState = state ?: androidx.compose.runtime.saveable.rememberSaveable(
        "albumsGrid",
        saver = androidx.compose.foundation.lazy.grid.LazyGridState.Saver,
    ) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = gridState,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(library.albums, key = { it.id }) { album ->
            AlbumTile(
                album = album,
                artworkUri = artworkResolver(album.trackIds.firstOrNull().orEmpty())?.absolutePath,
                onClick = { onOpenAlbum(album.id) },
                width = 170,
            )
        }
    }
    ScrollToTopButton(
        gridState = gridState,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
    )
    }
}

/** 歌手列表：头像优先用该歌手的专辑封面（内嵌图），没有才显示首字母 */
@Composable
fun ArtistsScreen(
    library: MusicLibrary,
    onOpenArtist: (String) -> Unit,
    artworkForArtist: (String) -> String? = { null },
    state: androidx.compose.foundation.lazy.LazyListState? = null,
) {
    if (library.artists.isEmpty()) {
        EmptyState(Icons.Rounded.Person, "没有歌手", "元数据里缺少艺人信息时，会显示为「未知歌手」。")
        return
    }
    val listState = state ?: rememberSavedListState("artistsList")
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    androidx.compose.foundation.lazy.LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        items(library.artists.size) { idx ->
            val artist = library.artists[idx]
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpenArtist(artist.name) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtistAvatar(name = artist.name, imagePath = artworkForArtist(artist.name), size = 52)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${artist.albumCount} 张专辑 · ${artist.trackCount} 首歌曲",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    ScrollToTopButton(
        listState = listState,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
    )
    }
}

/** 歌手头像：有图片用图片，没有用首字母渐变圆 */
@Composable
fun ArtistAvatar(name: String, imagePath: String?, size: Int = 52) {
    Box(
        Modifier
            .size(size.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (imagePath != null) {
            AsyncArtwork(imagePath, Modifier.fillMaxSize())
        } else {
            Text(
                name.take(1).uppercase(),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
            )
        }
    }
}

/** 流派：统一显示中文名 */
@Composable
fun GenresScreen(
    library: MusicLibrary,
    onOpenGenre: (String) -> Unit,
    state: androidx.compose.foundation.lazy.LazyListState? = null,
) {
    if (library.genres.isEmpty()) {
        EmptyState(Icons.Rounded.Album, "没有流派", "元数据中缺少流派标签时会归入「未分类」。")
        return
    }
    val listState = state ?: rememberSavedListState("genresList")
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    androidx.compose.foundation.lazy.LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(library.genres.size) { idx ->
            val genre = library.genres[idx]
            val (c1, c2) = genreColors(genre)
            Surface(
                onClick = { onOpenGenre(genre.name) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier
                        .background(Brush.horizontalGradient(listOf(c1.copy(alpha = 0.22f), c2.copy(alpha = 0.06f))))
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(
                            Brush.linearGradient(listOf(c1, c2))
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Album, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        genre.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${genre.trackCount} 首",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    ScrollToTopButton(
        listState = listState,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
    )
    }
}

fun genreColors(genre: GenreGroup): Pair<Color, Color> {
    val hue = ((genre.name.hashCode() % 360) + 360) % 360
    fun hsl(h: Float, s: Float, l: Float): Color {
        val c = (1 - kotlin.math.abs(2 * l - 1)) * s
        val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0f)
            h < 120 -> Triple(x, c, 0f)
            h < 180 -> Triple(0f, c, x)
            h < 240 -> Triple(0f, x, c)
            h < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(android.graphics.Color.rgb(((r + m) * 255).toInt(), ((g + m) * 255).toInt(), ((b + m) * 255).toInt()))
    }
    return hsl(hue.toFloat(), 0.55f, 0.48f) to hsl(((hue + 55) % 360).toFloat(), 0.55f, 0.36f)
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "AlbumsScreen", showBackground = true, heightDp = 500)
@Composable
private fun PreviewAlbumsScreen() {
    WenlioTheme {
        AlbumsScreen(
            library = PreviewData.library,
            artworkResolver = { null },
            onOpenAlbum = {},
        )
    }
}

@Preview(name = "ArtistsScreen", showBackground = true, heightDp = 400)
@Composable
private fun PreviewArtistsScreen() {
    WenlioTheme {
        ArtistsScreen(
            library = PreviewData.library,
            onOpenArtist = {},
            artworkForArtist = { null },
        )
    }
}

@Preview(name = "GenresScreen", showBackground = true, heightDp = 400)
@Composable
private fun PreviewGenresScreen() {
    WenlioTheme {
        GenresScreen(
            library = PreviewData.library,
            onOpenGenre = {},
        )
    }
}

@Preview(name = "ArtistAvatar", showBackground = true)
@Composable
private fun PreviewArtistAvatar() {
    WenlioTheme {
        Surface {
            androidx.compose.foundation.layout.Row(
                Modifier.padding(12.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                ArtistAvatar(name = "YOASOBI", imagePath = null, size = 52)
                ArtistAvatar(name = "Michael Jackson", imagePath = null, size = 52)
            }
        }
    }
}
