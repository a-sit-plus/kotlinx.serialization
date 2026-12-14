/*
 * Copyright 2017-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license.
 */
@file:OptIn(UnstableCborElementApi::class, ExperimentalSerializationApi::class)

package kotlinx.serialization.cbor

import kotlinx.serialization.*
import kotlinx.serialization.cbor.internal.*
import kotlin.test.*

// Reading a CborElement recurses into arrays and maps, so deeply nested input used to overflow the stack.
class CborNestingDepthTest {

    /** [depth] nested arrays around 0: `[[…[0]…]]`. */
    private fun nestedArrays(depth: Int) = "81".repeat(depth - 1) + "8100"

    /** [depth] nested maps: `{0: {0: … {0: 0} …}}`. */
    private fun nestedMaps(depth: Int) = "a100".repeat(depth) + "00"

    @Test
    fun testDefaultLimitAcceptsItsDepth() {
        assertEquals(400, Cbor.configuration.maxNestingDepth)
        Cbor.decodeFromHexString<CborElement>(nestedArrays(400))
        Cbor.decodeFromHexString<CborElement>(nestedMaps(400))
    }

    @Test
    fun testDefaultLimitRejectsDeeperInput() {
        assertFailsWithMessage<CborDecodingException>("Current nesting limit is 400") {
            Cbor.decodeFromHexString<CborElement>(nestedArrays(401))
        }
        assertFailsWithMessage<CborDecodingException>("Current nesting limit is 400") {
            Cbor.decodeFromHexString<CborElement>(nestedMaps(401))
        }
    }

    @Test
    fun testVeryDeepInputIsRejectedWithoutStackOverflow() {
        assertFailsWith<CborDecodingException> { Cbor.decodeFromHexString<CborElement>(nestedArrays(100_000)) }
    }

    @Test
    fun testLimitIsConfigurable() {
        val shallow = Cbor { maxNestingDepth = 2 }
        shallow.decodeFromHexString<CborElement>(nestedArrays(2))
        assertFailsWith<CborDecodingException> { shallow.decodeFromHexString<CborElement>(nestedArrays(3)) }
        assertEquals(2, Cbor(shallow) {}.configuration.maxNestingDepth)
    }

    @Test
    fun testTagsDoNotCountAsNesting() {
        // 1(1(…1([0])…)): tags are read in a loop, not recursively
        Cbor { maxNestingDepth = 1 }.decodeFromHexString<CborElement>("c1".repeat(1000) + "8100")
    }
}
