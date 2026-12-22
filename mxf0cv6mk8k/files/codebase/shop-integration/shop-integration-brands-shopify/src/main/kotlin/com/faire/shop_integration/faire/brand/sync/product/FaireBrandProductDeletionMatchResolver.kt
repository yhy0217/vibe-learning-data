package com.faire.shop_integration.faire.brand.sync.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import java.time.Duration

private const val TRY_LATER_DURATION_MINUTES = 10L

/**
 * Decides what a [FaireBrandProductDeletedJobHandler] run should do given which Faire products are currently
 * matched to the pos product, returning null when the handler should proceed with the deletion.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal object FaireBrandProductDeletionMatchResolver {
    fun resolve(
        matchedFaireProductTokens: Set<Token<PRODUCT>>,
        productToken: Token<PRODUCT>,
    ): JobRun? {
        val otherMatchedProducts = matchedFaireProductTokens - productToken
        if (otherMatchedProducts.isNotEmpty()) {
            return JobRun.skip(
                "Pos Product is still matched to other Faire products: $otherMatchedProducts",
            )
        }

        if (productToken in matchedFaireProductTokens) {
            return JobRun.tryLater(
                message = "Product $productToken is marked deleted but option deletions haven't been replicated yet",
                duration = Duration.ofMinutes(TRY_LATER_DURATION_MINUTES),
            )
        }

        return null
    }
}
