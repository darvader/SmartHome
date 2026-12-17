package com.darvader.smarthome.ledstrip.christmas.scan.core

/**
 * Codebook of the scan beacon. Must stay in step with TreeBeacon.cpp in the firmware.
 *
 * The strip loops [SLOTS] slots: slot 0 is all green, slots 1..15 show one bit of each LED's
 * codeword, red for 1 and blue for 0. A codeword is 10 data bits, 4 Hamming parity bits and an
 * overall parity bit (minimum distance 4). Only words with 5..10 set bits and at least 5 colour
 * changes are used, handed out with a stride so that neighbouring LEDs differ in many slots.
 */
class BeaconCode(val numLeds: Int) {
    /** Codeword of every LED. Bit j is shown in slot j + 1. */
    val words = IntArray(numLeds)
    val codebookSize: Int
    private val ledOfWord = IntArray(1 shl DATA_SLOTS) { -1 }

    init {
        val usable = ArrayList<Int>()
        for (data in 0 until 1024) {
            val word = encode(data)
            if (isUsable(word)) usable.add(word)
        }
        codebookSize = usable.size
        require(numLeds <= codebookSize) { "Too many LEDs for the codebook: $numLeds" }
        for (led in 0 until numLeds) {
            val word = usable[(led * STRIDE) % usable.size]
            words[led] = word
            ledOfWord[word] = led
        }
    }

    /** LED that shows [word], or -1 when no LED does. */
    fun ledOf(word: Int): Int = if (word in ledOfWord.indices) ledOfWord[word] else -1

    /** Whether [led] is red (true) or blue (false) in data slot [slot] (1..15). */
    fun isRed(led: Int, slot: Int): Boolean = (words[led] shr (slot - 1)) and 1 == 1

    companion object {
        const val SLOTS = 16
        const val DATA_SLOTS = 15
        private const val STRIDE = 233
        private val DATA_POSITIONS = intArrayOf(3, 5, 6, 7, 9, 10, 11, 12, 13, 14)

        fun encode(data: Int): Int {
            var word = data
            for (k in 0 until 4) {
                var parity = 0
                for (j in 0 until 10) {
                    if ((data shr j) and 1 == 1 && (DATA_POSITIONS[j] shr k) and 1 == 1) parity = parity xor 1
                }
                word = word or (parity shl (10 + k))
            }
            if (Integer.bitCount(word) and 1 == 1) word = word or (1 shl 14)
            return word
        }

        fun isUsable(word: Int): Boolean {
            val weight = Integer.bitCount(word)
            val transitions = Integer.bitCount((word xor (word shr 1)) and 0x3FFF)
            return weight in 5..10 && transitions >= 5
        }
    }
}
