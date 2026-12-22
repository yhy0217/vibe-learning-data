package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductRequest
import com.faire.retailers.internal_service.CreateInternalProductResponse
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureFamily
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.faire.createProduct
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder.CreateProductEventParameter
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationStatus
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

/**
 * Helper class to share product creation logic between auto product creation and brand catalog import flows.
 */
@Singleton
internal class FaireProductCreationHelper @Inject internal constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val shopifyProductCreationEventKinesisRecorder: ShopifyProductAutoCreationAttemptsKinesisRecorder,
) {
    fun pushProductToFaireAndMaybeFallbackToDraft(
        posProductId: Id<DbPosProduct>,
        product: CreateInternalProduct,
        brandToken: Token<BRAND>,
        posProductUpdatedAt: Instant? = null,
    ): CreateInternalProductResponse {
        return try {
            val eventParams = CreateProductEventParameter(
                brandToken = brandToken,
                posProductId = posProductId,
                desiredLifecycleState = product.lifecycleState,
                posProductUpdatedAt = posProductUpdatedAt,
            )
            withCreateProductEventRecorder(eventParams) {
                catalogsServiceClient.createProduct(
                    CreateInternalProductRequest(
                        product = product,
                        brandToken = brandToken.id,
                    ),
                )
            }
        } catch (e: ApiFailureException) {
            val isProductAutoCreationEnabled = productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandToken)

            if (isProductAutoCreationEnabled && shouldFallbackToCreatingProductAsDraft(product, e)) {
                logger.logFailure(e, metadata = mapOf("posProductId" to posProductId)) {
                    "Could not create product as PUBLISHED, falling back to DRAFT"
                }

                val draftProduct = convertProductToDraft(product)
                val fallbackEventParams = CreateProductEventParameter(
                    brandToken = brandToken,
                    posProductId = posProductId,
                    desiredLifecycleState = product.lifecycleState,
                    posProductUpdatedAt = posProductUpdatedAt,
                    fallbackToDraft = true,
                )
                withCreateProductEventRecorder(fallbackEventParams) {
                    catalogsServiceClient.createProduct(
                        CreateInternalProductRequest(
                            product = draftProduct,
                            brandToken = brandToken.id,
                        ),
                    )
                }
            } else {
                throw e
            }
        }
    }

    private fun withCreateProductEventRecorder(
        eventParam: CreateProductEventParameter,
        block: () -> CreateInternalProductResponse,
    ): CreateInternalProductResponse {
        val desiredLifecycleState = if (eventParam.fallbackToDraft) {
            DRAFT
        } else {
            eventParam.desiredLifecycleState
        }

        try {
            val createProductResponse = block()
            val successAutoCreationStatus = if (eventParam.fallbackToDraft) {
                ShopifyProductAutoCreationStatus.SUCCESS_FALLBACK_AS_DRAFT
            } else {
                ShopifyProductAutoCreationStatus.SUCCESS
            }

            shopifyProductCreationEventKinesisRecorder.record(
                brandToken = eventParam.brandToken,
                posProductId = eventParam.posProductId,
                status = successAutoCreationStatus,
                faireProductToken = createProductResponse.product!!.token,
                desiredLifecycleState = desiredLifecycleState,
                posProductUpdatedAt = eventParam.posProductUpdatedAt,
            )
            return createProductResponse
        } catch (e: ApiFailureException) {
            val failedAutoCreationStatus = if (eventParam.fallbackToDraft) {
                ShopifyProductAutoCreationStatus.FAILURE_FALLBACK_AS_DRAFT
            } else {
                ShopifyProductAutoCreationStatus.FAILURE
            }
            shopifyProductCreationEventKinesisRecorder.record(
                brandToken = eventParam.brandToken,
                posProductId = eventParam.posProductId,
                status = failedAutoCreationStatus,
                failureReason = e.failure.message,
                desiredLifecycleState = desiredLifecycleState,
                posProductUpdatedAt = eventParam.posProductUpdatedAt,
            )
            throw e
        }
    }

    private fun shouldFallbackToCreatingProductAsDraft(product: CreateInternalProduct, exception: Exception): Boolean {
        return exception is ApiFailureException &&
            exception.failure.reason.family != ApiFailureFamily.TRANSIENT &&
            product.lifecycleState == PUBLISHED
    }

    private fun convertProductToDraft(product: CreateInternalProduct): CreateInternalProduct {
        return product.copy(lifecycleState = DRAFT)
    }
}
