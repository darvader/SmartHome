package com.darvader.smarthome.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import com.darvader.smarthome.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

/**
 * The devices that answered the search, one chip each. The chosen one, where commands go, is
 * marked; while nothing has answered, [note] says so.
 */
class DeviceChips(
    private val group: ChipGroup,
    private val note: TextView,
    private val nothingFound: String,
    private val onChoose: (String) -> Unit,
) {
    private var shown: List<String> = emptyList()

    /** Call on the UI thread whenever the list of devices or the chosen one changed. */
    fun show(addresses: List<String>, chosen: String) {
        if (addresses != shown) {
            shown = addresses.toList()
            group.removeAllViews()
            val inflater = LayoutInflater.from(group.context)
            for (address in shown) {
                val chip = inflater.inflate(R.layout.chip_device, group, false) as Chip
                chip.id = View.generateViewId()
                chip.text = address
                chip.tag = address
                chip.setOnClickListener {
                    onChoose(address)
                    mark(address)
                }
                group.addView(chip)
            }
        }
        mark(chosen)
        when {
            shown.isEmpty() -> {
                note.text = nothingFound
                note.visibility = View.VISIBLE
            }
            chosen.isEmpty() -> {
                note.setText(R.string.devices_none_chosen)
                note.visibility = View.VISIBLE
            }
            else -> note.visibility = View.GONE
        }
    }

    private fun mark(chosen: String) {
        for (i in 0 until group.childCount) {
            val chip = group.getChildAt(i) as Chip
            chip.isChecked = chip.tag == chosen
        }
        if (chosen.isNotEmpty() && shown.isNotEmpty()) note.visibility = View.GONE
    }
}
