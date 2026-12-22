package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.changetracking.ChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import com.google.protobuf.faire.isEmpty
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.get

/**
 * Job to push product image changes from Shopify to Faire.
 */
internal data class FaireProductImagesChangedJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
    val changeSet: ChangeSet? = null,
    val pushAllImages: Boolean = false,
    val fields: Set<ContentSyncField>? = null,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

/**
 * Job handler to push product images from Shopify to Faire.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductImagesChangedJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyToFaireProductConverter: ShopifyToFaireProductConverter,
    private val imageContentSyncValidator: ImageContentSyncValidator,
    private val brandProductContentSyncService: BrandProductContentSyncService,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
    private val brandLinkScoping: BrandLinkScoping,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val shopifyToFaireImageMatcherFactory: ShopifyToFaireImageMatcher.Factory,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireProductImagesChangedJob>() {
    override fun handleInTokenScope(job: FaireProductImagesChangedJob): JobRun {
        val (brandToken, faireProductToken) = imageContentSyncValidator.validate(
            brandLinkToken = job.brandLinkToken,
            posProductId = job.posProductId,
            changeSet = job.changeSet,
            pushAll = job.pushAllImages,
        ).getOrThrowSkipJobException()

        val faireProduct = fetchProductOnFaire(
            brandToken = brandToken,
            faireProductToken = faireProductToken,
        ) ?: return JobRun.abort("No Faire product found for token: $faireProductToken")

        val updateProductResult = brandProductUpdatesPushService.updateProduct(
            faireProductToken = faireProductToken,
            updateProductRequest = buildUpdateProductImagesRequest(
                posProductId = job.posProductId,
                faireProductToken = faireProductToken,
                brandToken = brandToken,
                shopifyToFaireImageMatcher = shopifyToFaireImageMatcherFactory.create(product = faireProduct),
                existingFaireProduct = faireProduct,
                changeSet = job.changeSet,
                pushAllImages = job.pushAllImages,
                fields = job.fields,
            ),
            productSyncType = "images",
        )

        return when (updateProductResult) {
            is UpdateProductResult.Success -> JobRun.done(updateProductResult.message)
            is UpdateProductResult.TransientFailure -> JobRun.retry(updateProductResult.message)
            is UpdateProductResult.Error -> ImageSyncFailureResolver.resolve(
                faireProductToken = faireProductToken,
                error = updateProductResult,
            )
        }
    }

    private fun fetchProductOnFaire(
        brandToken: Token<BRAND>,
        faireProductToken: Token<PRODUCT>,
    ): InternalProduct? {
        val products = catalogsServiceClient.getProductsForBrandWithCursor(
            brandToken = brandToken.id,
            productTokens = setOf(faireProductToken.id),
            limit = GET_FAIRE_PRODUCTS_MINIMUM_LIMIT,
            includeDeleted = true,
        ).products

        return products.singleOrNull()
    }

    private fun buildUpdateProductImagesRequest(
        posProductId: Id<DbPosProduct>,
        faireProductToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        shopifyToFaireImageMatcher: ShopifyToFaireImageMatcher,
        existingFaireProduct: InternalProduct,
        pushAllImages: Boolean,
        changeSet: ChangeSet?,
        fields: Set<ContentSyncField>?,
    ): UpdateProductRequest {
        // imageContentSyncValidator.validate() already confirmed pushImages is enabled for this brand link
        // before this job ran, so only the field-scope check is needed here (no DB access required).
        val imagesInScope = fields.includes(ContentSyncField.IMAGES)
        val (brandProductUpdateWithoutFieldMask, productOptionTokenToPosOptionId) =
            transactor.callPrimaryReadOnly { session ->
                val matchedPosProductOptionsData = brandProductContentSyncService.getMatchedPosProductOptionsData(
                    session = session,
                    posProductId = posProductId,
                    brandLinkId = brandLinkScoping.brandLinkId,
                )

                val updateWithoutFieldMask = shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                    session = session,
                    dbPosProduct = session.load(posProductId),
                    faireProductToken = faireProductToken,
                    faireBrandToken = brandToken,
                    shopifyToFaireImageMatcher = shopifyToFaireImageMatcher,
                    existingFaireProduct = existingFaireProduct,
                    matchedPosProductOptionsData = matchedPosProductOptionsData,
                )

                val productOptionTokenToPosOptionId = matchedPosProductOptionsData.associate { optionData ->
                    optionData.faireProductOptionToken to optionData.dbPosProductOption.id
                }
                return@callPrimaryReadOnly Pair(updateWithoutFieldMask, productOptionTokenToPosOptionId)
            }

        val updateMaskBuilder = FieldMaskBuilder<BrandProductUpdate>()
        if (imagesInScope && (pushAllImages || changeSet?.containsProperty(DbPosProduct::imagesV2) == true)) {
            updateMaskBuilder.add(BrandProductUpdate::images)
        }

        val optionUpdatesWithFieldMask = if (imagesInScope) {
            addUpdateMaskToOptions(
                brandProductOptionUpdates = brandProductUpdateWithoutFieldMask.options,
                productOptionTokenToPosOptionId = productOptionTokenToPosOptionId,
                pushAllImages = pushAllImages,
                changeSet = changeSet,
            )
        } else {
            listOf()
        }
        if (optionUpdatesWithFieldMask.isNotEmpty()) {
            updateMaskBuilder.add(BrandProductUpdate::options)
        }

        val updateMask = updateMaskBuilder.build()
        if (updateMask.isEmpty()) {
            throw SkipJobException("Update mask is empty, no image changes to push")
        }

        return UpdateProductRequest(
            product = brandProductUpdateWithoutFieldMask.copy(
                updateMask = updateMask,
                options = optionUpdatesWithFieldMask,
            ),
        )
    }

    private fun addUpdateMaskToOptions(
        brandProductOptionUpdates: List<BrandProductOptionUpdate>,
        productOptionTokenToPosOptionId: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>>,
        pushAllImages: Boolean,
        changeSet: ChangeSet?,
    ): List<BrandProductOptionUpdate> {
        val optionsChangeSet = changeSet?.get(DbPosProduct::options)
        return brandProductOptionUpdates.filter { option ->
            shouldPushImageForOption(
                pushAllImages = pushAllImages,
                optionToken = option.token?.toToken(),
                productOptionTokenToPosOptionId = productOptionTokenToPosOptionId,
                optionsChangeSet = optionsChangeSet,
            )
        }.map { option ->
            option.copy(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::images)
                    .build(),
            )
        }
    }

    private fun shouldPushImageForOption(
        pushAllImages: Boolean,
        optionToken: Token<PRODUCT_OPTION>?,
        productOptionTokenToPosOptionId: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>>,
        optionsChangeSet: PropertyChange.Collection<*>?,
    ): Boolean {
        if (pushAllImages) {
            return true
        }

        val posOptionId = optionToken?.let { productOptionTokenToPosOptionId[it] }
            ?: return false

        val optionChangeSet = optionsChangeSet?.updated?.get(posOptionId)
        return optionChangeSet?.containsProperty(DbPosProductOption::imagesV2) == true
    }
}
