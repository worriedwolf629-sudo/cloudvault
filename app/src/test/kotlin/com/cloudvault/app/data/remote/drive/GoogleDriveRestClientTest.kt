package com.cloudvault.app.data.remote.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleDriveRestClientTest {

    private val client = GoogleDriveRestClient()

    @Test
    fun parseAboutQuota_extractsUsageLimitAndUser() {
        val rawJson = """
            {
              "storageQuota": {
                "limit": "16106127360",
                "usage": "1234567890",
                "usageInDrive": "1000000000",
                "usageInDriveTrash": "50000"
              },
              "user": {
                "displayName": "Alice",
                "emailAddress": "alice@gmail.com"
              }
            }
        """.trimIndent()

        val parsed = client.parseAboutQuota(rawJson)
        assertEquals(16106127360L, parsed.storageQuota?.limit?.toLongOrNull())
        assertEquals(1234567890L, parsed.storageQuota?.usage?.toLongOrNull())
        assertEquals("alice@gmail.com", parsed.user?.emailAddress)
    }

    @Test
    fun parseRangeEnd_extractsConfirmedLastByte() {
        assertEquals(4194303L, GoogleDriveRestClient.parseRangeEnd("bytes=0-4194303"))
        assertEquals(8388607L, GoogleDriveRestClient.parseRangeEnd("bytes=0-8388607"))
        assertNull(GoogleDriveRestClient.parseRangeEnd(null))
        assertNull(GoogleDriveRestClient.parseRangeEnd("invalid"))
    }

    @Test
    fun parseFileMetadata_extractsIdAndSize() {
        val json = """{"id":"1AbCdEf","name":"IMG_001.jpg","size":"524288","md5Checksum":"abc"}"""
        val meta = client.parseFileMetadata(json)
        assertEquals("1AbCdEf", meta.id)
        assertEquals("524288", meta.size)
        assertEquals("abc", meta.md5Checksum)
    }
}

