package com.cloudvault.app.domain.router

import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.domain.model.BackendType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderRouteResolverTest {

    private val resolver = FolderRouteResolver()

    @Test
    fun defaultRoutes_routesWhatsAppToTelegram() {
        val routes = resolver.defaultRoutes()
        val match = resolver.resolveMatchingRoute(
            routes = routes,
            bucketName = "WhatsApp Images",
            relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/",
            localPath = null,
        )

        assertEquals("whatsapp", match?.folderKey)
        assertEquals(BackendType.TELEGRAM, match?.preferredBackendType)
    }

    @Test
    fun specificFolderKey_takesPrecedenceOverBroadFolderKey() {
        val routes = listOf(
            FolderRouteEntity("whatsapp", "WhatsApp", BackendType.TELEGRAM),
            FolderRouteEntity("whatsapp documents", "WhatsApp Docs", BackendType.GOOGLE_DRIVE),
        )

        val match = resolver.resolveMatchingRoute(
            routes = routes,
            bucketName = "WhatsApp Documents",
            relativePath = "WhatsApp/Media/WhatsApp Documents/",
            localPath = null,
        )

        assertEquals("whatsapp documents", match?.folderKey)
        assertEquals(BackendType.GOOGLE_DRIVE, match?.preferredBackendType)
    }

    @Test
    fun unmatchedFolder_returnsNull() {
        val match = resolver.resolveMatchingRoute(
            routes = resolver.defaultRoutes(),
            bucketName = "Pictures",
            relativePath = "Pictures/Vacation/",
            localPath = null,
        )
        assertNull(match)
    }
}

