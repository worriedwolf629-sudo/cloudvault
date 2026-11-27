package com.cloudvault.app.domain.backend

import com.cloudvault.app.domain.model.BackendType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackendRegistry @Inject constructor(
    private val backends: Map<BackendType, @JvmSuppressWildcards StorageBackend>,
) {
    fun get(type: BackendType): StorageBackend {
        return backends[type]
            ?: throw IllegalStateException("No StorageBackend registered for $type")
    }

    fun getOrNull(type: BackendType): StorageBackend? = backends[type]
}

