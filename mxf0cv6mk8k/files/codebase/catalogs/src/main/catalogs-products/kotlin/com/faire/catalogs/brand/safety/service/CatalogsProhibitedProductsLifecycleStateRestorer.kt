package com.faire.catalogs.brand.safety.service

import com.faire.catalogs.brand.safety.metrics.ProductLifecycleStateRestoreMetric
import com.faire.catalogs.brand.safety.metrics.ProductLifecycleStateRestoreMetric.Labels.RESULT
import com.faire.catalogs.brand.safety.metrics.ProductLifecycleStateRestoreMetric.Result
import com.faire.catalogs.brand.safety.service.ProhibitedProductsLifecycleStateRestorer
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SAFETY)

private val INTERNAL_PRODUCT_REVIEW_CHANGE_SOURCE = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = Product.CreatedWith.ADMIN,
    createdWithApiPartnerToken = null,
)

@Singleton
@TagProductArea(ProductArea.BRAND_SAFETY)
internal class CatalogsProhibitedProductsLifecycleStateRestorer @Inject constructor(
    private val transactor: Transactor,
    private val productLifecycleStateService: ProductLifecycleStateService,
) : ProhibitedProductsLifecycleStateRestorer {
    override fun restore(productToken: Token<PRODUCT>, lifecycleStateBeforeRejection: Product.LifecycleState) {
        val currentLifecycleState = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByTokenOrNull(session, productToken)?.states?.lifecycleState
        }
        if (currentLifecycleState != UNPUBLISHED) {
            ProductLifecycleStateRestoreMetric.increment(RESULT withValue Result.SKIPPED_NOT_UNPUBLISHED)
            return
        }

        val error = productLifecycleStateService.updateProductStatesByToken(
            productTokens = listOf(productToken),
            state = lifecycleStateBeforeRejection,
            source = INTERNAL_PRODUCT_REVIEW_CHANGE_SOURCE,
        )[productToken]

        if (error == null) {
            ProductLifecycleStateRestoreMetric.increment(RESULT withValue Result.RESTORED)
        } else {
            ProductLifecycleStateRestoreMetric.increment(RESULT withValue Result.FAILED)
            logger.warn(
                message = "Failed to restore product lifecycle state after internal product review reversal",
                metadata = CustomLogDetails.metadata(
                    "productToken" to productToken.id,
                    "lifecycleStateBeforeRejection" to lifecycleStateBeforeRejection.name,
                    "reason" to error,
                ),
            )
        }
    }
}
