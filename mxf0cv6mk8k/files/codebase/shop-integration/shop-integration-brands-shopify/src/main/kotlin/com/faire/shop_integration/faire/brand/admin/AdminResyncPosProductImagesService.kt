package com.faire.shop_integration.faire.brand.admin

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.content_sync.BaseContentSyncValidator.ValidationResult.Invalid
import com.faire.shop_integration.faire.brand.sync.content_sync.BaseContentSyncValidator.ValidationResult.Valid
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.ImageContentSyncValidator
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminResyncPosProductImagesService @Inject internal constructor(
    private val linkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val imageContentSyncValidator: ImageContentSyncValidator,
) {
    fun resyncPosProductImageByExternalId(
        externalId: String,
    ) {
        val posProductId = transactor.callReplicaReadOnly { session ->
            PosProductQueries.findIdByExternalIdOrNull(
                session = session,
                posLinkId = linkScoping.posLinkId,
                externalId = externalId,
            )
        } ?: throw badRequest("No POS product found with external ID: $externalId")

        val validationResult = imageContentSyncValidator.validate(
            brandLinkToken = linkScoping.brandLinkToken,
            posProductId = posProductId,
            changeSet = null,
            pushAll = true,
        )
        if (validationResult !is Valid) {
            throw badRequest(
                "POS product with external ID $externalId is not eligible for image resync: " +
                    (validationResult as Invalid).reason,
            )
        }

        jobPublisher.publish(
            FaireProductImagesChangedJob(
                brandLinkToken = linkScoping.brandLinkToken,
                posProductId = posProductId,
                changeSet = null,
                pushAllImages = true,
            ),
        )
    }
}
