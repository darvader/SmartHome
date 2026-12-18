package com.darvader.smarthome.ui

import com.google.android.material.button.MaterialButton

/** Tiles of which one is chosen: tapping one marks it, unmarks the others and runs its action. */
fun chooseOne(tiles: List<Pair<MaterialButton, () -> Unit>>) {
    for ((tile, action) in tiles) {
        tile.isCheckable = true
        tile.setOnClickListener {
            for ((other, _) in tiles) other.isChecked = other === tile
            action()
        }
    }
}
