package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeModel
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Sends a finished position table to the tree's controller and checks that it arrived. */
object TreeUploader {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    /** Blocking; call from a background thread. Returns null on success, otherwise what went wrong. */
    fun upload(address: String, model: TreeModel): String? {
        val blob = model.toBlob()
        return try {
            val post = Request.Builder()
                .url("http://$address:$PORT/tree/points")
                .post(blob.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            client.newCall(post).execute().use { response ->
                if (!response.isSuccessful) {
                    return "The tree refused the table: ${response.code} ${response.body?.string().orEmpty()}"
                }
            }
            // The controller takes the table over in its main loop; give it a moment.
            Thread.sleep(800)
            val info = client.newCall(Request.Builder().url("http://$address:$PORT/tree/info").build())
                .execute().use { it.body?.string().orEmpty() }
            val crc = TreeModel.crcHex(blob)
            if (info.contains(crc) && info.contains("scan")) null else "Sent, but the tree reports another table: $info"
        } catch (e: Exception) {
            "Upload failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private const val PORT = 8090
}
