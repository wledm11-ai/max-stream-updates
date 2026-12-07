package com.maxstream.tv.network

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class SafeJsonTest {
    @Test fun heterogeneousIdsDoNotLosePrecisionOrThrow() {
        val row = JsonParser.parseString("""{"numeric":9007199254740993,"decimal":123.0,"string":"00017","null":null,"bool":true,"object":{}}""").asJsonObject
        assertEquals("9007199254740993", SafeJson.id(row, "numeric"))
        assertEquals("123", SafeJson.id(row, "decimal"))
        assertEquals("00017", SafeJson.id(row, "string"))
        assertEquals("", SafeJson.id(row, "null", "bool", "object"))
    }

    @Test fun invalidNumbersAndImagesAreSafe() {
        val row = JsonParser.parseString("""{"rating":{},"id":"not numeric","image":[null,"https://example.test/image.jpg",{}]}""").asJsonObject
        assertEquals(0.0, SafeJson.number(row, "rating"), 0.0)
        assertEquals(0, SafeJson.integer(row, "id"))
        assertEquals(listOf("https://example.test/image.jpg"), SafeJson.strings(row.get("image")))
    }

    @Test fun authAcceptsBooleanStringAndNumericValues() {
        listOf("1", "1.0", "\"1\"", "\"true\"", "true").forEach { assertTrue(SafeJson.bool(JsonParser.parseString(it))) }
        listOf("0", "false", "null", "{}", "[]").forEach { assertFalse(SafeJson.bool(JsonParser.parseString(it))) }
    }

    @Test fun streamsArraysOneRecordAtATime() {
        val reader = JsonReader(StringReader("""[{"stream_id":1},null,{"stream_id":"2"}]"""))
        val rows = ArrayList<JsonObject>()
        val count = SafeJson.readRows(reader, {}, rows::add)
        assertEquals(2, count)
        assertEquals(listOf("1", "2"), rows.map { SafeJson.id(it, "stream_id") })
    }

    @Test fun acceptsNumericObjectKeysAndWrappedArrays() {
        val rows = ArrayList<JsonObject>()
        SafeJson.readRows(JsonReader(StringReader("""{"12":{"name":"Name"}}""")), {}, rows::add)
        assertEquals("12", SafeJson.id(rows.single(), "id"))
        rows.clear()
        SafeJson.readRows(JsonReader(StringReader("""{"data":[{"id":3}]}""")), {}, rows::add)
        assertEquals("3", SafeJson.id(rows.single(), "id"))
    }

    @Test fun providerErrorNeverEchoesSecrets() {
        try {
            SafeJson.readRows(JsonReader(StringReader("""{"error":"password=sensitive"}""")), {}, {})
            throw AssertionError("Expected a safe error")
        } catch (error: CatalogException) {
            assertFalse(error.message.orEmpty().contains("sensitive"))
            assertFalse(error.retryable)
            assertEquals(null, error.cause)
        }
    }

    @Test(expected = CatalogException::class) fun trailingGarbageIsRejected() {
        SafeJson.readRows(JsonReader(StringReader("[] {}")).apply { isLenient = true }, {}, {})
    }
}
