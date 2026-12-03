package com.auramusic

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage

data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val artwork: Uri?,
    val uri: Uri
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility =
            (android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)

        val player = ExoPlayer.Builder(this).build()
        setContent {
            AuraTheme {
                AuraApp(
                    player = player,
                    scanTracks = { queryLocalAudio() }
                )
            }
        }
    }

    private fun queryLocalAudio(): List<LocalTrack> {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID
        )
        val tracks = mutableListOf<LocalTrack>()
        contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val albumId = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID))
                tracks += LocalTrack(
                    id = id,
                    title = cursor.getString(titleCol) ?: "Unknown title",
                    artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown artist",
                    album = cursor.getString(albumCol) ?: "Unknown album",
                    artwork = ContentUris.withAppendedId(
                        "content://media/external/audio/albumart".let(Uri::parse), albumId
                    ),
                    uri = ContentUris.withAppendedId(collection, id)
                )
            }
        }
        return tracks
    }
}

@Composable
private fun AuraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(
        background = Color(0xFF090D14),
        surface = Color(0xFF171B25),
        primary = Color(0xFFE6E9F5),
        onBackground = Color(0xFFF4F5FA),
        onSurface = Color(0xFFF4F5FA)
    ), content = content)
}

@Composable
private fun AuraApp(player: ExoPlayer, scanTracks: () -> List<LocalTrack>) {
    var tracks by remember { mutableStateOf(emptyList<LocalTrack>()) }
    var current by remember { mutableStateOf<LocalTrack?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf("Home") }
    var permissionGranted by remember {
        mutableStateOf(false)
    }

    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        if (granted) tracks = scanTracks()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(Unit) {
        permissionGranted = ContextCompat.checkSelfPermission(
            context,
            permission
        ) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) tracks = scanTracks()
    }

    val filtered = tracks.filter {
        it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
    }
    val playTrack: (LocalTrack) -> Unit = { track ->
        current = track
        player.setMediaItem(MediaItem.fromUri(track.uri))
        player.prepare()
        player.play()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF252B3B), Color(0xFF10141D), Color(0xFF070A10))
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 42.dp, bottom = 92.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Good evening,", color = Color(0xFFB7BDCD), fontSize = 18.sp)
                    Text("AURA MUSIC", fontSize = 27.sp, fontWeight = FontWeight.Bold)
                }
                GlassIcon(Icons.Default.MusicNote, "Local music")
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                item {
                    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        Column(Modifier.padding(22.dp)) {
                            Text("YOUR MUSIC, YOUR WAY", color = Color(0xFFBFC5D5), fontSize = 11.sp, letterSpacing = 2.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("Your offline
soundtrack.", fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (tracks.isEmpty()) "Scan your device to find music stored locally." else "${tracks.size} songs found on this device.",
                                color = Color(0xFFB9C0D0), fontSize = 14.sp
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = Color(0x44FFFFFF),
                                    shape = CircleShape,
                                    modifier = Modifier.clickable {
                                        if (permissionGranted) tracks = scanTracks()
                                        else permissionLauncher.launch(permission)
                                    }.border(1.dp, Color(0x66FFFFFF), CircleShape)
                                ) {
                                    Row(Modifier.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.SmartDisplay, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (tracks.isEmpty()) "Scan music" else "Rescan")
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (selectedTab == "Search") "Search your music" else "On this device", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("${tracks.size} tracks", color = Color(0xFF9EA6B8), fontSize = 12.sp)
                    }
                }
                if (selectedTab == "Search") {
                    item {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            placeholder = { Text("Songs, artists, albums") },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            singleLine = true
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            if (tracks.isEmpty()) "Your local songs will appear here after scanning." else "No matching songs.",
                            color = Color(0xFF9EA6B8),
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp)
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { track ->
                        TrackRow(track = track, selected = current?.id == track.id, onClick = { playTrack(track) })
                    }
                }
            }
        }

        if (current != null) {
            MiniPlayer(
                track = current!!,
                playing = isPlaying,
                onPlayPause = { if (player.isPlaying) player.pause() else player.play() },
                onNext = {
                    val index = tracks.indexOfFirst { it.id == current?.id }
                    if (index >= 0 && tracks.isNotEmpty()) playTrack(tracks[(index + 1) % tracks.size])
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 78.dp, start = 14.dp, end = 14.dp)
            )
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 10.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xCC171B25))
                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(30.dp))
                .padding(vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            BottomTab("Home", Icons.Default.Home, selectedTab == "Home") { selectedTab = "Home" }
            BottomTab("Search", Icons.Default.Search, selectedTab == "Search") { selectedTab = "Search" }
            BottomTab("Library", Icons.Default.LibraryMusic, selectedTab == "Library") { selectedTab = "Library" }
        }
    }
}

@Composable
private fun GlassPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(34.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0x66FFFFFF), Color(0x1EFFFFFF), Color(0x331C2638))
                )
            )
            .border(1.dp, Color(0x88FFFFFF), RoundedCornerShape(34.dp))
    ) { content() }
}

@Composable
private fun GlassIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String) {
    Box(
        Modifier.size(52.dp).clip(CircleShape)
            .background(Color(0x33FFFFFF))
            .border(1.dp, Color(0x77FFFFFF), CircleShape),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = Color.White) }
}

@Composable
private fun TrackRow(track: LocalTrack, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Color(0x553D526D) else Color(0x221FFFFFFF))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (track.artwork != null) {
            AsyncImage(model = track.artwork, contentDescription = "Album artwork", modifier = Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)))
        } else {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFF30394A)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Album, null)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Color(0xFFB1B8C8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.PlayArrow, null, tint = Color(0xFFDDE3F1))
    }
}

@Composable
private fun MiniPlayer(
    track: LocalTrack,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xEE303744), Color(0xEE171B24))))
            .border(1.dp, Color(0x99FFFFFF), RoundedCornerShape(24.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (track.artwork != null) AsyncImage(track.artwork, null, Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)))
        else Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF30394A)), contentAlignment = Alignment.Center) { Icon(Icons.Default.MusicNote, null) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color(0xFFB5BDCC), fontSize = 11.sp)
        }
        IconButton(onClick = onPlayPause) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause") }
        IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next track") }
    }
}

@Composable
private fun BottomTab(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    val tint by animateColorAsState(if (selected) Color.White else Color(0xFF9299A8), label = "tabTint")
    Column(
        Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp))
        Text(label, color = tint, fontSize = 10.sp)
    }
}
