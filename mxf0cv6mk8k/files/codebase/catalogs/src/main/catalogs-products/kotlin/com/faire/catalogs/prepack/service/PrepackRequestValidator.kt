package com.faire.catalogs.prepack.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.localization.StringTranslator
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.ProductCollection
import com.faire.service.ServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides validation for prepack requests.
 */
@Singleton
internal class PrepackRequestValidator @Inject constructor(
    private val prepackManager: PrepackManager,
    private val sessionDataProvider: SessionDataProvider,
    private val stringTranslator: StringTranslator,
) {
    fun validateCreateOrUpdatePrepackRequest(
        request: BatchUpdateProductCollectionsRequest,
    ) {
        validatePrepacks(request.collectionsToCreateOrUpdate)
        validateConflictingUpdates(request.collectionsToCreateOrUpdate, request.collectionsToDeleteTokens)
        validateOwnership(request.collectionsToCreateOrUpdate)
    }

    fun validateInternalBulkCreatePrepacksRequest(
        request: InternalBulkCreatePrepacksRequest,
    ) {
        validatePrepacks(request.prepacks)
    }

    fun validateInternalBulkUpdatePrepacksRequest(
        request: InternalBulkUpdatePrepacksRequest,
    ) {
        validatePrepacks(request.prepacks)
    }

    private fun validatePrepacks(prepacks: List<ProductCollection>) {
        PrepackRequestProtoValidator.validate(prepacks)

        for (collection in prepacks) {
            try {
                prepackManager.validatePrepackInternal(collection)
            } catch (serviceException: ServiceException) {
                throw badRequest(
                    stringTranslator.get(
                        "collection_api.errors.cannot_be_activated_batch",
                        stringTranslator.get(serviceException.localizedMessage!!.localizationKey),
                    ),
                )
            }
        }
    }

    private fun validateConflictingUpdates(prepacks: List<ProductCollection>, deletedTokens: List<String>) {
        if (prepacks.mapNotNull { it.token }.intersect(deletedTokens.toSet()).isNotEmpty()) {
            throw badRequest("Prepack cannot be both deleted and updated")
        }
    }

    private fun validateOwnership(prepacks: List<ProductCollection>) {
        val userSession = sessionDataProvider.getOrThrow()
        for (prepack in prepacks) {
            if (prepack.brandToken == null && !userSession.isEmployee) {
                throw badRequest("Brand token must be set")
            }
            userSession.checkUserOfBrand(prepack.brandToken!!.toToken<BRAND>())
        }
    }
}
