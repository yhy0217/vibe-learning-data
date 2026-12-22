package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.measurements.Measurements
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job to push product content changes from Shopify to Faire. This job supports updating the product
 * name, description, and option-level fields SKU, GTIN, weight, weight unit, and tariff code.
 */
internal data class FaireProductContentChangedJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
    val changeSet: ChangeSet? = null,
    val pushAllContent: Boolean = false,
    val fields: Set<ContentSyncField>? = null,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@OperationalDoc(
    purpose = """
        Pushes non-image product content (name, description, and option-level SKU, GTIN, weight, tariff code,
        and country of origin) from a Shopify product to its matched Faire product, for brands who opted in to
        content sync per field. Triggered when a Shopify webhook reports a relevant change, or as part of a
        brand-wide backfill via pushAllContent.
    """,
    failureImpact = """
        The Faire product keeps its previous field values until the next content change. Transient catalogs
        failures retry; unsyncable products are skipped or aborted per ContentSyncFailureResolver depending on
        the failure reason. No financial impact.
    """,
)
/**
 * Job handler to push product content from Shopify to Faire. This supports updating the product
 * name, description, and option-level fields SKU, GTIN, weight, weight unit, and tariff code.
 * Images are handled separately by [FaireProductImagesChangedJob].
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductContentChangedJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyToFaireProductConverter: ShopifyToFaireProductConverter,
    private val nonImageContentSyncValidator: NonImageContentSyncValidator,
    private val brandProductContentSyncService: BrandProductContentSyncService,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
    private val brandLinkScoping: BrandLinkScoping,
    private val contentSyncUpdateMaskCalculator: ContentSyncUpdateMaskCalculator,
    private val faireProductOptionMeasurementsFetcher: FaireProductOptionMeasurementsFetcher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireProductContentChangedJob>() {
    override fun handleInTokenScope(job: FaireProductContentChangedJob): JobRun {
        val (brandToken, faireProductToken) = nonImageContentSyncValidator.validate(
            brandLinkToken = job.brandLinkToken,
            posProductId = job.posProductId,
            changeSet = job.changeSet,
            pushAll = job.pushAllContent,
        ).getOrThrowSkipJobException()

        val contentSyncSettings = transactor.callPrimaryReadOnly { session ->
            session.load(brandLinkScoping.brandLinkId).toContentSyncSettings()
        }

        val shouldSyncOptionLevelFields = contentSyncUpdateMaskCalculator.shouldPushOptionLevelFields(
            pushAllContent = job.pushAllContent,
            changeSet = job.changeSet,
            contentSyncSettings = contentSyncSettings,
            fields = job.fields,
        )

        val shouldPushWeight = shouldSyncOptionLevelFields && contentSyncUpdateMaskCalculator.shouldPushWeight(
            pushAllContent = job.pushAllContent,
            changeSet = job.changeSet,
            contentSyncSettings = contentSyncSettings,
            fields = job.fields,
        )

        val existingFaireMeasurementsByOptionToken = if (shouldPushWeight) {
            faireProductOptionMeasurementsFetcher.fetch(faireProductToken)
                ?: throw SkipJobException("No Faire product found for token: $faireProductToken")
        } else {
            mapOf()
        }

        val updateProductResult = brandProductUpdatesPushService.updateProduct(
            faireProductToken = faireProductToken,
            updateProductRequest = buildUpdateProductContentRequest(
                posProductId = job.posProductId,
                faireProductToken = faireProductToken,
                brandToken = brandToken,
                contentSyncSettings = contentSyncSettings,
                shouldSyncOptionLevelFields = shouldSyncOptionLevelFields,
                existingFaireMeasurementsByOptionToken = existingFaireMeasurementsByOptionToken,
                changeSet = job.changeSet,
                pushAllContent = job.pushAllContent,
                fields = job.fields,
            ),
            productSyncType = "content",
        )

        return when (updateProductResult) {
            is UpdateProductResult.Success -> JobRun.done(updateProductResult.message)
            is UpdateProductResult.TransientFailure -> JobRun.retry(updateProductResult.message)
            is UpdateProductResult.Error -> ContentSyncFailureResolver.resolve(
                faireProductToken = faireProductToken,
                error = updateProductResult,
            )
        }
    }

    private fun buildUpdateProductContentRequest(
        posProductId: Id<DbPosProduct>,
        faireProductToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        contentSyncSettings: ContentSyncSettings,
        shouldSyncOptionLevelFields: Boolean,
        existingFaireMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements>,
        changeSet: ChangeSet?,
        pushAllContent: Boolean,
        fields: Set<ContentSyncField>?,
    ): UpdateProductRequest {
        val (brandProductUpdateWithoutFieldMask, productOptionTokenToPosOptionId, invalidGtinsByProductOptionToken) =
            transactor.callPrimaryReadOnly { session ->
                val matchedPosProductOptionsData = if (shouldSyncOptionLevelFields) {
                    brandProductContentSyncService.getMatchedPosProductOptionsData(
                        session = session,
                        posProductId = posProductId,
                        brandLinkId = brandLinkScoping.brandLinkId,
                    )
                } else {
                    listOf()
                }

                val dbPosProduct = session.load(posProductId)
                val conversion = shopifyToFaireProductConverter.toFaireBrandProductUpdateForContentSyncWithGtinValidation(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    faireProductToken = faireProductToken,
                    faireBrandToken = brandToken,
                    matchedPosProductOptionsData = matchedPosProductOptionsData,
                    existingFaireMeasurementsByOptionToken = existingFaireMeasurementsByOptionToken,
                )

                val productOptionTokenToPosOptionId = matchedPosProductOptionsData.associate { optionData ->
                    optionData.faireProductOptionToken to optionData.dbPosProductOption.id
                }
                return@callPrimaryReadOnly Triple(
                    conversion.productUpdate,
                    productOptionTokenToPosOptionId,
                    conversion.invalidGtinsByProductOptionToken,
                )
            }

        return contentSyncUpdateMaskCalculator.buildUpdateRequest(
            brandLinkToken = brandLinkScoping.brandLinkToken,
            brandProductUpdateWithoutFieldMask = brandProductUpdateWithoutFieldMask,
            productOptionTokenToPosOptionId = productOptionTokenToPosOptionId,
            invalidGtinsByProductOptionToken = invalidGtinsByProductOptionToken,
            existingFaireMeasurementsByOptionToken = existingFaireMeasurementsByOptionToken,
            shouldSyncOptionLevelFields = shouldSyncOptionLevelFields,
            pushAllContent = pushAllContent,
            changeSet = changeSet,
            contentSyncSettings = contentSyncSettings,
            fields = fields,
        )
    }
}
