/*
 * Copyright 2017-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license.
 */
@file:OptIn(ExperimentalSerializationApi::class, ExperimentalUnsignedTypes::class)

package kotlinx.serialization.cbor.internal

import kotlinx.serialization.*
import kotlinx.serialization.cbor.*

/**
 * [CborTreeReader] reads CBOR data from [parser] and constructs a [CborElement] tree.
 */
@UnstableCborElementApi
internal class CborTreeReader(
    // there is no schema here, so the only configuration value that applies is maxNestingDepth
    private val configuration: CborConfiguration,
    private val parser: StreamingCborParser
) {
    /** The number of arrays and maps that enclose the item being read. */
    private var depth = 0

    /** Reads an array or a map, rejecting input nested deeper than [CborConfiguration.maxNestingDepth]. */
    private inline fun <T> nested(read: () -> T): T {
        if (++depth > configuration.maxNestingDepth) throw CborDecodingException(
            "CBOR input is too nested and may be impossible to parse without stack overflow. " +
                "Current nesting limit is ${configuration.maxNestingDepth}. " +
                "To adjust it, use 'maxNestingDepth' in 'Cbor {}' builder."
        )
        return read().also { depth-- }
    }

    /**
     * Reads the next CBOR element from the parser.
     */
    @OptIn(UnsafeCborElementApi::class)
    fun read(): CborElement {
        // Read any tags before the actual value
        val tags = readTags()

        if (parser.isEof()) throw CborDecodingException("Unexpected EOF")

        val majorType = parser.curByte and MAJOR_TYPE_MASK
        val result = when (majorType) { // Get major type from the first 3 bits
            HEADER_POSITIVE -> { // Major type 0: unsigned integer
                val value = parser.nextULong()
                CborInteger(value, isPositive = true, tags = tags)
            }

            HEADER_NEGATIVE -> { // Major type 1: negative integer
                val value = parser.nextULong() + 1uL
                CborInteger(value, isPositive = false, tags = tags)
            }

            HEADER_BYTE_STRING -> { // Major type 2: byte string
                UnsafeCborByteStringOperations.wrapByteArray(parser.nextByteString(), tags = tags)
            }

            HEADER_STRING -> { // Major type 3: text string
                CborString(parser.nextString(), tags = tags)
            }

            HEADER_ARRAY -> { // Major type 4: array
                nested { readArray(tags) }
            }

            HEADER_MAP -> { // Major type 5: map
                nested { readMap(tags) }
            }

            HEADER_SIMPLE -> { // Major type 7: simple/float/break
                when (parser.curByte) {
                    FALSE, TRUE -> {
                        CborBoolean(parser.nextBoolean(null), tags = tags)
                    }

                    NULL -> {
                        parser.nextNull(null)
                        CborNull(tags = tags)
                    }

                    UNDEFINED -> {
                        parser.skipElement(null)
                        CborUndefined(tags = tags)
                    }

                    // Half/Float32/Float64
                    NEXT_HALF, NEXT_FLOAT, NEXT_DOUBLE -> CborFloat(parser.nextDouble(null), tags = tags)
                    else -> throw CborDecodingException(
                        "Invalid simple value or float type: ${parser.curByte.toString(16).uppercase()}"
                    )
                }
            }

            else -> {
                val errByte = parser.curByte shr 5
                throw CborDecodingException("Invalid CBOR major type: $errByte")
            }
        }
        return result
    }

    /**
     * Reads any tags preceding the current value.
     * @return An array of tags, possibly empty
     */
    private fun readTags(): ULongArray {
        if (parser.curByte and MAJOR_TYPE_MASK != HEADER_TAG) return EMPTY_TAGS

        val tags = mutableListOf<ULong>()
        while ((parser.curByte and MAJOR_TYPE_MASK) == HEADER_TAG) { // Major type 6: tag
            tags.add(parser.nextTag())
        }
        return tags.toULongArray()
    }

    private fun readArray(tags: ULongArray): CborArray {
        val size = parser.startArray(null)
        val elements = mutableListOf<CborElement>()

        if (size >= 0) {
            // Definite length array
            repeat(size) {
                elements.add(read())
            }
        } else {
            // Indefinite length array
            while (!parser.isEnd()) {
                elements.add(read())
            }
            parser.end()
        }

        return CborArray(elements, tags = tags)
    }

    private fun readMap(tags: ULongArray): CborMap {
        val size = parser.startMap(null)
        val elements = mutableMapOf<CborElement, CborElement>()
        // RFC 8949, Section 5.6. Reported once the map has been read, so that malformed input is reported as such.
        var duplicateKey: CborElement? = null
        fun put(key: CborElement, value: CborElement) {
            if (elements.containsKey(key)) duplicateKey = duplicateKey ?: key else elements[key] = value
        }

        if (size >= 0) {
            // Definite length map
            repeat(size) {
                put(read(), read())
            }
        } else {
            // Indefinite length map
            while (!parser.isEnd()) {
                put(read(), read())
            }
            parser.end()
        }
        duplicateKey?.let { throw CborDecodingException("Duplicate map key: $it") }

        return CborMap(elements, tags = tags)
    }
}
