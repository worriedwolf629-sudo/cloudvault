package com.cloudvault.app.domain.router

import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.domain.model.BackendType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Matches a discovered media item's bucket/relative path against user-configured per-folder routes.
 */
@Singleton
class FolderRouteResolver @Inject constructor() {

    fun defaultRoutes(): List<FolderRouteEntity> = listOf(
        FolderRouteEntity(
            folderKey = "whatsapp",
            displayName = "WhatsApp Media",
            preferredBackendType = BackendType.TELEGRAM,
            isEnabled = true,
        ),
        FolderRouteEntity(
            folderKey = "camera",
            displayName = "Camera",
            preferredBackendType = null,
            isEnabled = true,
        ),
        FolderRouteEntity(
            folderKey = "downloads",
            displayName = "Downloads",
            preferredBackendType = null,
            isEnabled = true,
        ),
        FolderRouteEntity(
            folderKey = "documents",
            displayName = "Documents",
            preferredBackendType = null,
            isEnabled = true,
        ),
    )

    fun resolveMatchingRoute(
        routes: List<FolderRouteEntity>,
        bucketName: String?,
        relativePath: String?,
        localPath: String?,
    ): FolderRouteEntity? {
        val haystack = listOfNotNull(bucketName, relativePath, localPath)
            .joinToString(" ")
            .lowercase()
        if (haystack.isBlank()) return null

        // Longest key first so specific folders (e.g., "whatsapp documents") beat "whatsapp".
        return routes
            .sortedByDescending { it.folderKey.length }
            .firstOrNull { route ->
                val needle = route.folderKey.trim().lowercase()
                needle.isNotEmpty() && haystack.contains(needle)
            }
    }
}

