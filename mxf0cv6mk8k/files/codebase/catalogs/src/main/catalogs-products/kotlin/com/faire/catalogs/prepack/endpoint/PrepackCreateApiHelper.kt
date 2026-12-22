package com.faire.catalogs.prepack.endpoint

import com.faire.catalogs.prepack.service.PrePackOwnershipChecker
import com.faire.catalogs.prepack.service.PrepackManager
import com.faire.catalogs.prepack.service.PrepackRequestValidator
import com.faire.common.TokenType.PREPACK
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.BatchUpdateProductCollectionsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides helper methods for creating or updating prepacks.
 */
@Singleton
internal class PrepackCreateApiHelper @Inject constructor(
    private val prepackManager: PrepackManager,
    private val prepackRequestValidator: PrepackRequestValidator,
    private val prePackOwnershipChecker: PrePackOwnershipChecker,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun createOrUpdatePrepackBatch(
        request: BatchUpdateProductCollectionsRequest,
    ): BatchUpdateProductCollectionsResponse {
        prepackRequestValidator.validateCreateOrUpdatePrepackRequest(request)

        val brandTokenInSession = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken
            ?: return BatchUpdateProductCollectionsResponse()

        // Validate ownership of the prepacks to be updated or deleted
        val prepackTokensToUpdateOrDelete =
            request.collectionsToCreateOrUpdate.mapNotNullToSet { it.token?.toToken<PREPACK>() } +
                request.collectionsToDeleteTokens.mapToSet { it.toToken() }

        if (!prePackOwnershipChecker.brandOwnsAllPrepacks(brandTokenInSession, prepackTokensToUpdateOrDelete)) {
            throw SessionData.sessionException()
        }

        return prepackManager.createOrUpdatePrepacksBatch(
            request.collectionsToCreateOrUpdate,
            request.collectionsToDeleteTokens,
        )
    }
}
