package com.dextop.browser.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.databinding.ItemProfileRowBinding
import com.dextop.browser.profiles.BrowserProfile

class ProfilesAdapter(
    private val onLaunch: (BrowserProfile) -> Unit,
    private val onEdit: (BrowserProfile) -> Unit,
    private val onMore: (BrowserProfile, View) -> Unit
) : RecyclerView.Adapter<ProfilesAdapter.VH>() {

    private var items: List<BrowserProfile> = emptyList()
    private var activeProfileId: String = BrowserProfile.DEFAULT_PROFILE_ID

    fun submit(profiles: List<BrowserProfile>, activeId: String) {
        items = profiles
        activeProfileId = activeId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemProfileRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position], items[position].id == activeProfileId)
    }

    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemProfileRowBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(profile: BrowserProfile, isActive: Boolean) {
            binding.viewColorDot.backgroundTintList = ColorStateList.valueOf(profile.colorTag.colorHex)
            binding.tvProfileName.text = profile.name
            binding.tvActiveChip.visibility = if (isActive) View.VISIBLE else View.GONE
            binding.tvHardwareLine.text = profile.hardwareSummary()

            val regionParts = buildList {
                add(profile.proxy.displaySummary())
                if (profile.timezoneOverride.isNotBlank()) add(profile.timezoneOverride)
                if (profile.localeOverride.isNotBlank()) add(profile.localeOverride)
            }
            binding.tvProxyRegionLine.text = regionParts.joinToString(" · ")

            if (profile.notes.isNotBlank()) {
                binding.tvNotesLine.visibility = View.VISIBLE
                binding.tvNotesLine.text = profile.notes
            } else {
                binding.tvNotesLine.visibility = View.GONE
            }

            binding.btnLaunchProfile.text = if (isActive) "Active ✓" else "Launch"
            binding.btnLaunchProfile.isEnabled = !isActive
            binding.btnLaunchProfile.setOnClickListener {
                if (!isActive) onLaunch(profile)
            }
            binding.btnEditProfile.setOnClickListener { onEdit(profile) }
            binding.btnProfileMore.setOnClickListener { onMore(profile, it) }
            binding.root.setOnClickListener {
                if (!isActive) onLaunch(profile) else onEdit(profile)
            }
        }
    }
}
