package com.metrolist.desktop.state.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.SongItem
import java.io.File
import javax.sound.sampled.AudioSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

enum class DjSet(val label: String) { MIX("For you"), FAVOURITES("Favourites"), REDISCOVER("Rediscover") }

/** A DJ that drives Meld's own player, so skip, pause and crossfade behave as usual. */
object DesktopDj {
    private val scope = MainScope()
    private var job: Job? = null
    var active by mutableStateOf(false)
        private set
    var message by mutableStateOf("Your own DJ, built from your listening")
        private set
    var maleVoice by mutableStateOf(false)

    fun start(set: DjSet) {
        job?.cancel()
        active = true
        message = "Picking your songs"
        job = scope.launch {
            val songs = withContext(Dispatchers.IO) { pick(set) }
            if (songs.isEmpty()) {
                message = "Play or like a few songs first, then try again"
                active = false
                return@launch
            }
            val crossfadeBefore = PlayerState.crossfadeEnabled
            try {
                PlayerState.crossfadeEnabled = true
                PlayerState.playTrack(songs.first(), songs, startPlayingOverride = true)
                val ids = songs.map { it.id }.toSet()
                var count = 0
                snapshotFlow { PlayerState.currentTrack }.distinctUntilChanged { a, b -> a?.id == b?.id }.collectLatest { song ->
                    if (song == null) return@collectLatest
                    // Choosing something outside the set ends the DJ.
                    if (song.id !in ids) {
                        // The previous song can still show until the player switches over.
                        if (count > 0) stop()
                        return@collectLatest
                    }
                    if (count % 3 == 0) speak(line(song, count == 0, set))
                    count++
                }
            } finally {
                PlayerState.crossfadeEnabled = crossfadeBefore
            }
        }
    }

    fun stop() {
        job?.cancel()
        active = false
        message = "DJ stopped"
    }

    private suspend fun pick(set: DjSet): List<SongItem> {
        val dao = GlobalContext.get().get<MusicDatabase>().dao()
        val liked = dao.likedSongsByCreateDateAsc().first().shuffled()
        val favourite = dao.mostPlayedSongs(0L, limit = 60).first().shuffled()
        val suggested = dao.quickPicks().first().shuffled()
        val forgotten = dao.forgottenFavorites().first().shuffled()
        val pool = when (set) {
            DjSet.MIX -> (suggested.take(15) + favourite.take(15) + liked.take(15)).shuffled()
            DjSet.FAVOURITES -> (favourite + liked).shuffled()
            DjSet.REDISCOVER -> forgotten.ifEmpty { liked }
        }
        // Keep the same artist from playing twice in a row where possible.
        val left = pool.map { it.toSongItem() }.distinctBy { it.id }.take(40).toMutableList()
        val ordered = mutableListOf<SongItem>()
        while (left.isNotEmpty()) {
            val last = ordered.lastOrNull()?.artists?.firstOrNull()?.name
            val index = left.indexOfFirst { it.artists.firstOrNull()?.name != last }.coerceAtLeast(0)
            ordered += left.removeAt(index)
        }
        return ordered
    }

    private fun line(song: SongItem, first: Boolean, set: DjSet): String {
        val by = song.artists.firstOrNull()?.name?.let { " by $it" }.orEmpty()
        if (first) {
            val hour = java.time.LocalTime.now().hour
            val hello = if (hour < 12) "Good morning" else if (hour < 17) "Good afternoon" else "Good evening"
            return "$hello, I'm your DJ. This is your ${set.label} set, and we're starting with ${song.title}$by."
        }
        return listOf(
            "Keeping it going with ${song.title}$by.",
            "Here's one I think you'll enjoy. ${song.title}$by.",
            "Next up, ${song.title}$by.",
        ).random()
    }

    private suspend fun speak(text: String) {
        message = text
        val wav = withContext(Dispatchers.IO) { synthesise(text) } ?: return
        val before = PlayerState.volume
        try {
            PlayerState.setVolumeLevel(before * 0.35f)
            val clip = AudioSystem.getClip()
            try {
                AudioSystem.getAudioInputStream(wav).use { clip.open(it) }
                clip.start()
                delay(clip.microsecondLength / 1000 + 150)
            } finally {
                clip.close()
            }
        } finally {
            PlayerState.setVolumeLevel(before)
            wav.delete()
        }
    }

    private fun synthesise(text: String): File? = runCatching {
        val resources = File(System.getProperty("compose.application.resources.dir") ?: return@runCatching null)
        val home = listOf(File(resources, "dj-voice"), File(resources, "windows/dj-voice")).first { it.isDirectory }
        val model = if (maleVoice) "en_US-joe-medium.onnx" else "en_US-kristin-medium.onnx"
        val out = File.createTempFile("meld-dj", ".wav")
        val process = ProcessBuilder(File(home, "piper/piper.exe").path, "-m", File(home, model).path, "-f", out.path)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        process.outputStream.use { it.write((text + "\n").toByteArray()) }
        val finished = process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) process.destroy()
        out.takeIf { finished && it.length() > 44 }
    }.getOrNull()
}
