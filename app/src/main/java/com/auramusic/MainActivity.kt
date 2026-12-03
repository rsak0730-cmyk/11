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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Locale

private val Ink = Color(0xFF070A12)
private val Muted = Color(0xFFADB4C7)
private val Violet = Color(0xFF9B8CFF)
private val Glass = Color(0x3AFFFFFF)

data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val duration: Long,
    val uri: Uri
) {
    val artwork: Uri
        get() = ContentUris.withAppendedId(
            Uri.parse("content://media/external/audio/albumart"), albumId
        )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        val player = ExoPlayer.Builder(this).build()
        setContent {
            AuraTheme {
                AuraApp(
                    player = player,
                    scanTracks = { readLocalTracks() }
                )
            }
        }
    }

    private fun readLocalTracks(): List<LocalTrack> {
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
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION
        )
        val result = mutableListOf<LocalTrack>()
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
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val albumId = cursor.getLong(albumIdCol)
                result += LocalTrack(
                    id = id,
                    title = cursor.getString(titleCol) ?: "Unknown title",
                    artist = cursor.getString(artistCol)?.takeUnless { it == "<unknown>" } ?: "Unknown artist",
                    album = cursor.getString(albumCol)?.takeUnless { it == "<unknown>" } ?: "Unknown album",
                    albumId = albumId,
                    duration = cursor.getLong(durationCol),
                    uri = ContentUris.withAppendedId(collection, id)
                )
            }
        }
        return result
    }
}

@Composable
private fun AuraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Ink,
            surface = Color(0xFF171A28),
            primary = Violet,
            onBackground = Color(0xFFF5F5FC),
            onSurface = Color(0xFFF5F5FC)
        ),
        content = {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Ink,
                contentColor = Color(0xFFF5F5FC)
            ) {
                content()
            }
        }
    )
}

@Composable
private fun AuraApp(player: ExoPlayer, scanTracks: () -> List<LocalTrack>) {
    val context = LocalContext.current
    var tracks by remember { mutableStateOf(emptyList<LocalTrack>()) }
    var recent by remember { mutableStateOf(emptyList<LocalTrack>()) }
    var current by remember { mutableStateOf<LocalTrack?>(null) }
    var playing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Home") }
    var libraryFilter by remember { mutableStateOf("Songs") }
    var showPlayer by remember { mutableStateOf(false) }
    var permissionGranted by remember { mutableStateOf(false) }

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
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val index = player.currentMediaItemIndex
                current = tracks.getOrNull(index)
                current?.let { selected ->
                    recent = (listOf(selected) + recent.filterNot { it.id == selected.id }).take(12)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(Unit) {
        permissionGranted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) tracks = scanTracks()
    }

    val visibleTracks = tracks.filter {
        query.isBlank() || it.title.contains(query, true) ||
            it.artist.contains(query, true) || it.album.contains(query, true)
    }

    fun play(track: LocalTrack) {
        val index = tracks.indexOfFirst { it.id == track.id }
        if (index < 0) return
        player.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) }, index, 0L)
        player.prepare()
        player.play()
        current = track
        recent = (listOf(track) + recent.filterNot { it.id == track.id }).take(12)
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(
                colors = listOf(Color(0xFF171B30), Color(0xFF080B14), Color(0xFF05070D)),
                start = androidx.compose.ui.geometry.Offset.Zero,
                end = androidx.compose.ui.geometry.Offset(900f, 1700f)
            )
        )
    ) {
        if (showPlayer && current != null) {
            NowPlayingScreen(
                track = current!!,
                player = player,
                playing = playing,
                onBack = { showPlayer = false },
                onToggle = { if (player.isPlaying) player.pause() else player.play() },
                onNext = { if (player.hasNextMediaItem()) player.seekToNextMediaItem() },
                onPrevious = { if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() }
            )
        } else {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(bottom = 112.dp)
            ) {
                when (tab) {
                    "Home" -> HomeScreen(
                        tracks = tracks,
                        recent = recent,
                        current = current,
                        onScan = {
                            if (permissionGranted) tracks = scanTracks()
                            else permissionLauncher.launch(permission)
                        },
                        onPlay = ::play,
                        onOpenPlayer = { showPlayer = true }
                    )
                    "Search" -> SearchScreen(
                        query = query,
                        onQuery = { query = it },
                        tracks = visibleTracks,
                        onPlay = ::play
                    )
                    else -> LibraryScreen(
                        tracks = tracks,
                        filter = libraryFilter,
                        onFilter = { libraryFilter = it },
                        onPlay = ::play
                    )
                }
            }

            if (current != null) {
                MiniPlayer(
                    track = current!!,
                    playing = playing,
                    onOpen = { showPlayer = true },
                    onToggle = { if (player.isPlaying) player.pause() else player.play() },
                    onNext = { if (player.hasNextMediaItem()) player.seekToNextMediaItem() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(
                        start = 14.dp, end = 14.dp, bottom = 88.dp
                    )
                )
            }

            BottomBar(
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
            )
        }
    }
}


@Composable
private fun AuraLogoMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val upper = Path().apply {
            moveTo(size.width * 0.06f, size.height * 0.48f)
            cubicTo(size.width * 0.30f, size.height * 0.05f, size.width * 0.43f, size.height * 0.12f, size.width * 0.58f, size.height * 0.34f)
            cubicTo(size.width * 0.73f, size.height * 0.56f, size.width * 0.82f, size.height * 0.57f, size.width * 0.98f, size.height * 0.20f)
        }
        val lower = Path().apply {
            moveTo(size.width * 0.06f, size.height * 0.60f)
            cubicTo(size.width * 0.28f, size.height * 0.34f, size.width * 0.43f, size.height * 0.42f, size.width * 0.59f, size.height * 0.58f)
            cubicTo(size.width * 0.75f, size.height * 0.74f, size.width * 0.87f, size.height * 0.65f, size.width * 0.98f, size.height * 0.44f)
        }
        val glow = Brush.linearGradient(listOf(Color(0xFFB8AEFF), Color(0xFF8D7BFF), Color(0xFFE2DFFF)))
        drawPath(upper, glow, style = Stroke(width = size.height * 0.085f, cap = StrokeCap.Round))
        drawPath(lower, glow, style = Stroke(width = size.height * 0.055f, cap = StrokeCap.Round))
    }
}

@Composable
private fun HomeScreen(
    tracks: List<LocalTrack>,
    recent: List<LocalTrack>,
    current: LocalTrack?,
    onScan: () -> Unit,
    onPlay: (LocalTrack) -> Unit,
    onOpenPlayer: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AuraLogoMark(Modifier.size(width = 48.dp, height = 38.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Good evening,", color = Muted, fontSize = 18.sp)
                        Text("AURA MUSIC", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    }
                }
                GlassCircleButton(Icons.Default.NotificationsNone, "Notifications", onClick = {})
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 20.dp), radius = 38.dp) {
                Box(Modifier.fillMaxWidth().height(236.dp)) {
                    if (tracks.isNotEmpty()) {
                        AsyncImage(
                            model = tracks.first().artwork,
                            contentDescription = "Local album artwork",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            alpha = 0.42f
                        )
                    }
                    Box(Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(listOf(Color(0xD9080B16), Color(0x55222B45), Color(0x33070A12)))
                    ))
                    Column(Modifier.align(Alignment.CenterStart).padding(24.dp)) {
                        Text("YOUR MUSIC", color = Color(0xFFD5D7E7), fontSize = 11.sp, letterSpacing = 2.sp)
                        Spacer(Modifier.height(9.dp))
                        Text("Made for\\nyour moments", fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (tracks.isEmpty()) "Your offline library starts here." else "${tracks.size} songs on this device",
                            color = Color(0xFFD0D2DF), fontSize = 14.sp
                        )
                        Spacer(Modifier.height(16.dp))
                        GlassActionButton(
                            label = if (tracks.isEmpty()) "Find my music" else "Play music",
                            icon = Icons.Default.PlayArrow,
                            onClick = { if (tracks.isEmpty()) onScan() else onPlay(tracks.first()) }
                        )
                    }
                }
            }
        }
        item {
            SectionHeading("Recently Played", if (recent.isEmpty()) " " else "${recent.size} tracks")
        }
        if (recent.isEmpty()) {
            item {
                EmptyPanel(
                    title = if (tracks.isEmpty()) "No music found yet" else "Nothing played yet",
                    subtitle = if (tracks.isEmpty()) "Allow access to audio files to show your real music." else "Play a song and it will appear here.",
                    action = if (tracks.isEmpty()) "Scan device" else null,
                    onAction = onScan
                )
            }
        } else {
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    recent.forEach { track ->
                        ArtworkCard(track = track, onClick = { onPlay(track) })
                    }
                }
            }
        }
        item { SectionHeading("Your Music", "${tracks.size} songs") }
        if (tracks.isEmpty()) {
            item {
                EmptyPanel(
                    title = "Your library is empty",
                    subtitle = "AURA MUSIC only shows audio files stored on this device. Nothing is preloaded.",
                    action = "Scan device",
                    onAction = onScan
                )
            }
        } else {
            items(tracks.take(8), key = { it.id }) { track ->
                TrackRow(track = track, selected = current?.id == track.id, onClick = { onPlay(track) })
            }
        }
    }
}

@Composable
private fun SearchScreen(
    query: String,
    onQuery: (String) -> Unit,
    tracks: List<LocalTrack>,
    onPlay: (LocalTrack) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Text("Search", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            placeholder = { Text("Search songs, artists, albums") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, "Clear") } },
            singleLine = true,
            shape = RoundedCornerShape(22.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Violet,
                unfocusedBorderColor = Color(0x557F849A),
                focusedContainerColor = Color(0x331FFFFFFF),
                unfocusedContainerColor = Color(0x221FFFFFFF)
            )
        )
        Spacer(Modifier.height(18.dp))
        if (tracks.isEmpty()) {
            EmptyPanel(
                title = if (query.isBlank()) "Search your offline library" else "No matching tracks",
                subtitle = if (query.isBlank()) "Search runs on music found on this device." else "Try a different song, artist or album name."
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                items(tracks, key = { it.id }) { track -> TrackRow(track, false) { onPlay(track) } }
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    tracks: List<LocalTrack>,
    filter: String,
    onFilter: (String) -> Unit,
    onPlay: (LocalTrack) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Your Library", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("${tracks.size}", color = Muted, fontSize = 13.sp)
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Songs", "Albums", "Artists").forEach { label ->
                FilterChip(
                    selected = filter == label,
                    onClick = { onFilter(label) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF6D62B7),
                        selectedLabelColor = Color.White,
                        labelColor = Muted
                    )
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when (filter) {
            "Albums" -> {
                val albums = tracks.distinctBy { it.album + it.artist }
                if (albums.isEmpty()) EmptyPanel("No albums found", "Albums from your device will appear here.")
                else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(albums, key = { it.id }) { track ->
                        TrackRow(track, false) { onPlay(track) }
                    }
                }
            }
            "Artists" -> {
                val artists = tracks.distinctBy { it.artist }
                if (artists.isEmpty()) EmptyPanel("No artists found", "Artists from your device will appear here.")
                else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(artists, key = { it.id }) { track ->
                        TrackRow(track, false) { onPlay(track) }
                    }
                }
            }
            else -> {
                if (tracks.isEmpty()) EmptyPanel("No songs found", "Scan or add audio files to your device to build your library.")
                else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(tracks, key = { it.id }) { track -> TrackRow(track, false) { onPlay(track) } }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingScreen(
    track: LocalTrack,
    player: ExoPlayer,
    playing: Boolean,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player, track.id) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.takeIf { it > 0 } ?: track.duration
            delay(500)
        }
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            GlassCircleButton(Icons.Default.KeyboardArrowDown, "Back", onBack)
            Text("NOW PLAYING", color = Muted, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.align(Alignment.CenterVertically))
            GlassCircleButton(Icons.Default.MoreVert, "More options", onClick = {})
        }
        Spacer(Modifier.weight(0.4f))
        GlassPanel(Modifier.fillMaxWidth(), radius = 34.dp) {
            AsyncImage(
                model = track.artwork,
                contentDescription = "Album artwork for ${track.title}",
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(7.dp).clip(RoundedCornerShape(28.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
            )
        }
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlassCircleButton(Icons.Default.FavoriteBorder, "Like", onClick = {})
        }
        Spacer(Modifier.height(24.dp))
        Slider(
            value = if (duration > 0) position.coerceAtMost(duration).toFloat() / duration else 0f,
            onValueChange = { fraction -> if (duration > 0) player.seekTo((fraction * duration).toLong()) },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Color(0x447F849A))
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(position), color = Muted, fontSize = 12.sp)
            Text(formatTime(duration), color = Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", modifier = Modifier.size(34.dp)) }
            Surface(
                shape = CircleShape,
                color = Color(0xFF7469C6),
                modifier = Modifier.size(76.dp).clickable(onClick = onToggle)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", modifier = Modifier.size(38.dp))
                }
            }
            IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", modifier = Modifier.size(34.dp)) }
        }
        Spacer(Modifier.weight(0.6f))
        GlassPanel(Modifier.fillMaxWidth(), radius = 22.dp) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.QueueMusic, null, tint = Violet)
                Spacer(Modifier.width(12.dp))
                Text("Playing from your device library", color = Muted, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ArtworkCard(track: LocalTrack, onClick: () -> Unit) {
    Column(Modifier.width(138.dp).clickable(onClick = onClick)) {
        AsyncImage(
            model = track.artwork,
            contentDescription = "Artwork for ${track.album}",
            modifier = Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(22.dp))
                .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(22.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop
        )
        Spacer(Modifier.height(8.dp))
        Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TrackRow(track: LocalTrack, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(if (selected) Color(0x553D416E) else Color(0x1EFFFFFF))
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = track.artwork,
            contentDescription = "Album artwork",
            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.artist} • ${track.album}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.PlayArrow, null, tint = Color(0xFFE5E5F2))
    }
}

@Composable
private fun MiniPlayer(
    track: LocalTrack,
    playing: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xEE39374F), Color(0xF0191D2B))))
            .border(1.dp, Color(0x88FFFFFF), RoundedCornerShape(24.dp))
            .clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(track.artwork, null, Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onToggle) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause") }
        IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next track") }
    }
}

@Composable
private fun BottomBar(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .background(Color(0xE91A1D2A))
            .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(30.dp))
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        listOf(
            Triple("Home", Icons.Default.Home, "Home"),
            Triple("Search", Icons.Default.Search, "Search"),
            Triple("Library", Icons.Default.LibraryMusic, "Your Library")
        ).forEach { (key, icon, label) ->
            val tint by animateColorAsState(if (selected == key) Color.White else Color(0xFF969CAF), label = "navTint")
            Column(
                Modifier.clip(RoundedCornerShape(18.dp)).clickable { onSelect(key) }
                    .background(if (selected == key) Color(0x554D4B83) else Color.Transparent)
                    .padding(horizontal = 18.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
                Text(label, color = tint, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, trailing: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(trailing, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun EmptyPanel(
    title: String,
    subtitle: String,
    action: String? = null,
    onAction: () -> Unit = {}
) {
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 20.dp), radius = 25.dp) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.Start) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(5.dp))
            Text(subtitle, color = Muted, fontSize = 13.sp)
            if (action != null) {
                Spacer(Modifier.height(14.dp))
                GlassActionButton(action, Icons.Default.FolderOpen, onAction)
            }
        }
    }
}

@Composable
private fun GlassPanel(
    modifier: Modifier = Modifier,
    radius: androidx.compose.ui.unit.Dp = 28.dp,
    content: @Composable () -> Unit
) {
    Box(
        modifier.clip(RoundedCornerShape(radius))
            .background(Brush.linearGradient(listOf(Color(0x66FFFFFF), Color(0x1CFFFFFF), Color(0x331E2740))))
            .border(1.dp, Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0x337F8DAD), Color(0x77969CC5))), RoundedCornerShape(radius))
    ) { content() }
}

@Composable
private fun GlassActionButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Color(0x44FFFFFF))
            .border(1.dp, Color(0x88FFFFFF), CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, fontWeight = FontWeight.Medium, fontSize = 13.sp)
    }
}

@Composable
private fun GlassCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Color(0x33FFFFFF))
            .border(1.dp, Color(0x77FFFFFF), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = Color.White) }
}

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)
}
