/*
 * Copyright 2017-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license.
 */
@file:OptIn(UnstableCborElementApi::class, ExperimentalSerializationApi::class)

package kotlinx.serialization.cbor

import kotlinx.serialization.*
import kotlinx.serialization.cbor.internal.*
import kotlin.test.*

// Text strings used to be decoded leniently: invalid UTF-8 became U+FFFD, and chunks were joined before decoding.
class CborUtf8Test {

    @Serializable
    data class Text(val a: String = "")

    /** Text strings whose UTF-8 is invalid (RFC 3629, Section 3), each as a definite-length text string. */
    private val invalid = mapOf(
        "a lone continuation byte" to "6180",
        "a byte that never appears in UTF-8" to "61ff",
        "an overlong encoding" to "62c0af",
        "an overlong three-byte encoding" to "63e080af",
        "an encoded surrogate" to "63eda080",
        "a code point beyond U+10FFFF" to "64f4908080",
        "a truncated sequence" to "62e282",
        "a truncated sequence at the end" to "6261e2",
    )

    @Test
    fun testInvalidUtf8IsRejectedAsString() {
        for ((case, hex) in invalid) {
            val exception = assertFailsWith<CborDecodingException>(case) { Cbor.decodeFromHexString<String>(hex) }
            assertTrue(exception.message!!.contains("Text string is not valid UTF-8"), case)
        }
    }

    @Test
    fun testInvalidUtf8IsRejectedAsCborElement() {
        for ((case, hex) in invalid) {
            val exception = assertFailsWith<CborDecodingException>(case) { Cbor.decodeFromHexString<CborElement>(hex) }
            assertTrue(exception.message!!.contains("Text string is not valid UTF-8"), case)
        }
    }

    @Test
    fun testInvalidUtf8IsRejectedAsPropertyValue() {
        assertFailsWithMessage<CborDecodingException>("Text string is not valid UTF-8") {
            Cbor.decodeFromHexString<Text>("a1616161ff")
        }
    }

    @Test
    fun testInvalidUtf8IsRejectedAsKey() {
        assertFailsWithMessage<CborDecodingException>("Text string is not valid UTF-8") {
            Cbor { ignoreUnknownKeys = true }.decodeFromHexString<Text>("a161ff6161")
        }
        assertFailsWithMessage<CborDecodingException>("Text string is not valid UTF-8") {
            Cbor.decodeFromHexString<CborElement>("a161ff6161")
        }
    }

    @Test
    fun testChunkSplittingACodePointIsRejected() {
        // "€" (E2 82 AC) split into the chunks E2 82 and AC
        assertFailsWithMessage<CborDecodingException>("Text string is not valid UTF-8") {
            Cbor.decodeFromHexString<String>("7f62e28261acff")
        }
        assertFailsWithMessage<CborDecodingException>("Text string is not valid UTF-8") {
            Cbor.decodeFromHexString<CborElement>("7f62e28261acff")
        }
    }

    @Test
    fun testInvalidChunkIsRejected() {
        assertFailsWithMessage<CborDecodingException>("Text string is not valid UTF-8") {
            Cbor.decodeFromHexString<String>("7f616161ffff")
        }
    }

    @Test
    fun testValidUtf8Decodes() {
        assertEquals("a€😀", Cbor.decodeFromHexString<String>("6861e282acf09f9880"))
        assertEquals("\u0000￿􏿿", Cbor.decodeFromHexString<String>("6800efbfbff48fbfbf"))
    }

    @Test
    fun testChunksOfWholeCodePointsDecode() {
        assertEquals("€a", Cbor.decodeFromHexString<String>("7f63e282ac6161ff"))
        assertEquals(CborString("€a"), Cbor.decodeFromHexString<CborElement>("7f63e282ac6161ff"))
    }

    @Test
    fun testByteStringsAreNotDecodedAsText() {
        assertEquals(CborByteString(byteArrayOf(-1)), Cbor.decodeFromHexString<CborElement>("41ff"))
    }
}
