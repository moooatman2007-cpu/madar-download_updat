package com.example.data.repository

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class GradeRemotePayloadSerializationTest {

    @Test
    fun `grade insert payload serializes without Any serializer`() {
        val payload = GradeInsertPayload(
            id = "grade-id",
            teacherId = "teacher-id",
            name = "الأول الإعدادي",
            displayOrder = 1
        )

        val json = Json.parseToJsonElement(Json.encodeToString(payload)).jsonObject

        assertEquals("grade-id", json["id"]?.jsonPrimitive?.content)
        assertEquals("teacher-id", json["teacher_id"]?.jsonPrimitive?.content)
        assertEquals("الأول الإعدادي", json["name"]?.jsonPrimitive?.content)
        assertEquals("1", json["display_order"]?.jsonPrimitive?.content)
    }

    @Test
    fun `grade update payload serializes mixed fields with declared types`() {
        val payload = GradeUpdatePayload(
            name = "الثاني الإعدادي",
            displayOrder = 2
        )

        val json = Json.parseToJsonElement(Json.encodeToString(payload)).jsonObject

        assertEquals("الثاني الإعدادي", json["name"]?.jsonPrimitive?.content)
        assertEquals("2", json["display_order"]?.jsonPrimitive?.content)
    }

    @Test
    fun `grade name update payload serializes with expected column name`() {
        val payload = GradeNameUpdatePayload(name = "الثالث الإعدادي")

        val json = Json.parseToJsonElement(Json.encodeToString(payload)).jsonObject

        assertEquals("الثالث الإعدادي", json["name"]?.jsonPrimitive?.content)
    }
}
