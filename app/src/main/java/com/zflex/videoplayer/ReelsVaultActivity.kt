package com.zflex.videoplayer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.widget.ViewPager2
import com.zflex.videoplayer.databinding.ActivityReelsPlayerBinding

class ReelsVaultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReelsPlayerBinding
    private lateinit var vaultManager: ReelsVaultManager
    private var adapter: ReelsPagerAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReelsPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        vaultManager = ReelsVaultManager(this)
        val reels = vaultManager.getReelsSortedByName()
        val playable = ReelsPagerAdapter.fromReels(reels)
        val startIndex = intent.getIntExtra("START_INDEX", 0).coerceIn(0, maxOf(0, playable.lastIndex))

        val pagerAdapter = ReelsPagerAdapter(playable)
        adapter = pagerAdapter
        binding.vpReels.adapter = pagerAdapter

        if (playable.isNotEmpty()) {
            binding.vpReels.setCurrentItem(startIndex, false)
            binding.vpReels.post { pagerAdapter.setActivePage(startIndex) }
        }

        binding.vpReels.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                pagerAdapter.setActivePage(position)
            }
        })
    }

    override fun onPause() {
        super.onPause()
        adapter?.pauseAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        adapter?.releaseAll()
    }
}
