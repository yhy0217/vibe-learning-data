package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.client.logFailure
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)

@Singleton
internal class BrandProductUpdatesPushService @Inject internal constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) {
    /**
     * Pushes product updates to Faire through the InternalProductsApi.
     * This requires that the request provides a field mask to update only specified product fields.
     *
     * @param faireProductToken is the token of the product to update.
     * @param updateProductRequest the product update request containing the fields to update.
     * @param productSyncType the type of product sync, used for logging.
     */
    fun updateProduct(
        faireProductToken: Token<PRODUCT>,
        updateProductRequest: UpdateProductRequest,
        productSyncType: String,
        suppressApiBadRequests: Boolean = false,
    ): UpdateProductResult {
        return try {
            val requestWithSource = updateProductRequest.copy(
                source = updateProductRequest.source
                    ?: ProductCreationSource.SHOP_INTEGRATION_SOURCE.toProto(),
            )
            val response = catalogsServiceClient.updateProduct(requestWithSource)
            UpdateProductResult.Success(
                message = "Updated product $faireProductToken $productSyncType on Faire.",
                response = response,
            )
        } catch (exception: ApiFailureException) {
            if (exception.shouldRetry) {
                logger.logFailure(exception)
                UpdateProductResult.TransientFailure(
                    message = "Failed to sync product [$faireProductToken] $productSyncType with Faire.",
                    exception = exception,
                )
            } else {
                /**
                 * ProductManager will throw BadRequests if the product is not ready to be published
                 * and we want to avoid flooding ERROR-level logs with those validation errors. The most common ones being:
                 * missing images, counterfeit products, invalid price ratio
                 */
                val isProductManagerValidationError = exception.failure.reason == ApiFailureReason.BAD_REQUEST &&
                    exception.failure.isProductRejection

                if (suppressApiBadRequests && isProductManagerValidationError) {
                    logger.info(
                        message = "Product does not meet publishing requirements",
                        metadata = mapOf(
                            "productToken" to faireProductToken,
                            "validationMessage" to (exception.failure.httpBody ?: "unknown error"),
                        ),
                    )
                } else {
                    logger.error(
                        message = "Failed to sync product $productSyncType to Faire",
                        metadata = mapOf("productToken" to faireProductToken),
                        throwable = exception,
                    )
                }

                UpdateProductResult.Error(
                    "Failed to sync product [$faireProductToken] $productSyncType with Faire due to non-transient error.",
                    exception = exception,
                )
            }
        }
    }

    sealed interface UpdateProductResult {
        data class Success(val message: String, val response: UpdateProductResponse) : UpdateProductResult
        data class TransientFailure(val message: String, val exception: ApiFailureException) : UpdateProductResult
        data class Error(val message: String, val exception: ApiFailureException) : UpdateProductResult
    }
}

/**
 * Whether a `BAD_REQUEST` means the catalogs API rejected the *product* rather than the request itself.
 *
 * ProductManager reports a product that is not publishable by naming the offending field or its own status
 * type. A bare `INVALID_ARGUMENT` carrying neither is the fallback mapping in `GrpcExceptionMapper` for a
 * request catalogs refused outright, which means we built a malformed update — a defect on our side, not a
 * problem with the product. Only meaningful for [ApiFailureReason.BAD_REQUEST].
 */
internal val ApiFailure.isProductRejection: Boolean
    get() = fieldName != null || serviceErrorCode != GrpcStatus.INVALID_ARGUMENT.name
