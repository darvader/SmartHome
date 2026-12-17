package com.darvader.smarthome.ledstrip.christmas.scan

import android.content.Context
import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeModel
import java.io.File

/** Keeps the map of the last scan on the phone, so the tree screen can draw the real tree. */
object TreeStore {
    private fun table(context: Context) = File(context.filesDir, "tree_map.bin")
    private fun flags(context: Context) = File(context.filesDir, "tree_map_measured.bin")

    fun save(context: Context, model: TreeModel) {
        try {
            table(context).writeBytes(model.toBlob())
            flags(context).writeBytes(ByteArray(model.count) { if (model.measured[it]) 1 else 0 })
        } catch (e: Exception) {
            // The scan result is still on screen; only the picture on the tree screen stays old.
        }
    }

    fun load(context: Context): TreeModel? {
        return try {
            val blob = table(context).takeIf { it.exists() }?.readBytes() ?: return null
            val measured = flags(context).takeIf { it.exists() }?.readBytes()?.let { bytes -> BooleanArray(bytes.size) { bytes[it] != 0.toByte() } }
            TreeModel.fromBlob(blob, measured)
        } catch (e: Exception) {
            null
        }
    }
}
