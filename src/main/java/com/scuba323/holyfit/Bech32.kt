package com.scuba323.holyfit

/**
 * Copyright (c) 2020-2023 Rasmus Andersson
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
_ A checksum of length 6 must be present at the end of the string. The checksum is calculated over the HRP and the data part. The checksum is a 30-bit value.
_
 * SOFTWARE.
 */
object Bech32 {
  private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
  private val GENERATOR = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

  fun decode(str: String, limit: Int = 90): Decoded {
    require(str.length <= limit) { "string too long" }
    var lower = false
    var upper = false
    for (c in str) {
      if (c.code in 97..122) {
        lower = true
      } else if (c.code in 65..90) {
        upper = true
      }
    }
    require(!(lower && upper)) { "mixed case" }
    val s = str.lowercase()
    val pos = s.lastIndexOf('1')
    require(pos != -1) { "missing separator" }
    val hrp = s.substring(0, pos)
    require(hrp.length in 1..83) { "invalid hrp" }
    val data = IntArray(s.length - pos - 1)
    for (i in pos + 1 until s.length) {
      val d = CHARSET.indexOf(s[i])
      require(d != -1) { "invalid character" }
      data[i - pos - 1] = d
    }
    require(verifyChecksum(hrp, data)) { "invalid checksum" }
    return Decoded(hrp, data.copyOfRange(0, data.size - 6))
  }

  private fun polymod(values: IntArray): Int {
    var chk = 1
    for (v in values) {
      val b = chk shr 25
      chk = (chk and 0x1ffffff) shl 5 xor v
      for (i in 0..4) {
        if (b shr i and 1 == 1) {
          chk = chk xor GENERATOR[i]
        }
      }
    }
    return chk
  }

  private fun expandHrp(hrp: String): IntArray {
    val ret = IntArray(hrp.length * 2 + 1)
    for (i in hrp.indices) {
      ret[i] = hrp[i].code shr 5
    }
    ret[hrp.length] = 0
    for (i in hrp.indices) {
      ret[i + hrp.length + 1] = hrp[i].code and 31
    }
    return ret
  }

  private fun verifyChecksum(hrp: String, data: IntArray): Boolean {
    return polymod(expandHrp(hrp) + data) == 1
  }

  fun fromWords(words: IntArray): ByteArray {
    val numBytes = words.size * 5 / 8
    val bytes = ByteArray(numBytes)
    var bits = 0
    var acc = 0
    var bitcount = 0
    for (word in words) {
      acc = (acc shl 5) or word
      bitcount += 5
      if (bitcount >= 8) {
        bits++
        bytes[bits - 1] = (acc shr (bitcount - 8)).toByte()
        bitcount -= 8
      }
    }
    if (bitcount > 0 && (acc shl (8 - bitcount)) and 0xFF != 0) {
      throw Exception("invalid padding")
    }
    return bytes
  }

  data class Decoded(val hrp: String, val data: IntArray)
}