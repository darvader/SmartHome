package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.FrameObs
import com.darvader.smarthome.ledstrip.christmas.scan.core.SessionLog
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.zip.GZIPOutputStream

/** Writes a scan session (see [SessionLog]) to a gzip file so it can be replayed off the phone. */
class SessionRecorder(val file: File, header: Map<String, Any>) {
    private val writer = BufferedWriter(OutputStreamWriter(GZIPOutputStream(FileOutputStream(file)), Charsets.UTF_8), 1 shl 16)
    var frames = 0
        private set

    init {
        SessionLog.writeHeader(writer, header)
    }

    @Synchronized
    fun write(frame: FrameObs) {
        SessionLog.writeFrame(writer, frame)
        frames++
    }

    @Synchronized
    fun close() {
        writer.close()
    }
}
