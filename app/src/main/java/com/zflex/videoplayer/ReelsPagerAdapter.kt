package com.zflex.videoplayer

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.SeekBar
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.zflex.videoplayer.databinding.ItemReelPageBinding
import java.io.File
import java.util.Locale

data class PlayableVideo(
    val title: String,
    val uri: Uri
)

class ReelsPagerAdapter(
    private val items: List<PlayableVideo>
) : RecyclerView.Adapter<ReelsPagerAdapter.ReelViewHolder>() {

    private val holders = mutableMapOf<Int, ReelViewHolder>()
    private var activePosition: Int = -1

    inner class ReelViewHolder(val binding: ItemReelPageBinding) : RecyclerView.ViewHolder(binding.root) {
        var player: ExoPlayer? = null
        private val handler = Handler(Looper.getMainLooper())
        private var isUserSeeking = false

        private val progressRunnable = object : Runnable {
            override fun run() {
                val p = player
                if (p != null && !isUserSeeking) {
                    val dur = p.duration.coerceAtLeast(0L)
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    if (dur > 0L) {
                        binding.seekBarVideo.max = 1000
                        val prog = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
                        binding.seekBarVideo.progress = prog
                    }
                    binding.tvTimeStatus.text = "${formatTime(pos)} / ${formatTime(dur)}"
                }
                handler.postDelayed(this, 300L)
            }
        }

        fun bind(item: PlayableVideo, position: Int) {
            binding.tvVideoTitle.text = item.title
            binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

            releasePlayer()

            val exo = ExoPlayer.Builder(binding.root.context).build().apply {
                setMediaItem(MediaItem.fromUri(item.uri))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
                playWhenReady = (position == activePosition)
            }

            player = exo
            binding.playerView.player = exo

            binding.seekBarVideo.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = exo.duration.coerceAtLeast(0L)
                        if (dur > 0L) {
                            val targetPos = (dur * progress) / 1000L
                            binding.tvTimeStatus.text = "${formatTime(targetPos)} / ${formatTime(dur)}"
                        }
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    isUserSeeking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val dur = exo.duration.coerceAtLeast(0L)
                    val prog = seekBar?.progress ?: 0
                    if (dur > 0L) {
                        exo.seekTo((dur * prog) / 1000L)
                    }
                    isUserSeeking = false
                }
            })

            handler.removeCallbacks(progressRunnable)
            handler.post(progressRunnable)
        }

        fun setActive(active: Boolean) {
            player?.let { exo ->
                if (active) {
                    exo.playWhenReady = true
                    exo.play()
                } else {
                    exo.pause()
                    exo.playWhenReady = false
                }
            }
        }

        fun releasePlayer() {
            handler.removeCallbacks(progressRunnable)
            binding.playerView.player = null
            player?.release()
            player = null
        }

        private fun formatTime(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val min = totalSec / 60L
            val sec = totalSec % 60L
            return String.format(Locale.US, "%02d:%02d", min, sec)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ReelViewHolder {
        val binding = ItemReelPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ReelViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ReelViewHolder, position: Int) {
        holders[position] = holder
        holder.bind(items[position], position)
    }

    override fun onViewRecycled(holder: ReelViewHolder) {
        super.onViewRecycled(holder)
        holder.releasePlayer()
    }

    override fun getItemCount(): Int = items.size

    fun setActivePage(position: Int) {
        activePosition = position
        holders.forEach { (pos, holder) ->
            holder.setActive(pos == position)
        }
    }

    fun pauseAll() {
        holders.values.forEach { it.setActive(false) }
    }

    fun releaseAll() {
        holders.values.forEach { it.releasePlayer() }
        holders.clear()
    }

    companion object {
        fun fromReels(reels: List<ReelItem>): List<PlayableVideo> {
            return reels.map { PlayableVideo(title = it.title, uri = Uri.fromFile(File(it.filePath))) }
        }
    }
}
