package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.flatMapToSet
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceFetcher
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class VerifiedExternalPricesByOptionToken(
    val verifiedExternalPrices: Map<Token<PRODUCT_OPTION>, List<VerifiedExternalPrice>>,
)

/**
 * Produces the verified external prices for a product's options, keyed by option token.
 *
 * Prepack constituents are fetched alongside the product's own options because a prepack's option token is not
 * among [Product.options] — it is reachable only through [PrepacksProducer.PrepacksData], and omitting it would
 * silently drop the badge on prepack-only products.
 *
 * A missing entry means no verification is on file, and the badge simply does not render; the fetcher already
 * returns only the tokens it has, so absence needs no special handling here.
 */
@Singleton
internal class VerifiedPriceBadgeProducer @Inject constructor(
    private val verifiedExternalPriceFetcher: VerifiedExternalPriceFetcher,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        prepacksData: PrepacksProducer.PrepacksData,
    ): VerifiedExternalPricesByOptionToken {
        val productOptionTokens = product.options.mapNotNullToSet { it.token?.toToken<PRODUCT_OPTION>() }
        val prepackConstituentTokens = prepacksData.publishedPrepacks.flatMapToSet { prepack ->
            prepack.items.mapNotNull { it.productOptionToken?.toToken<PRODUCT_OPTION>() }
        }
        val productOptionTokensToFetch = productOptionTokens + prepackConstituentTokens

        return VerifiedExternalPricesByOptionToken(
            verifiedExternalPriceFetcher.fetch(productOptionTokensToFetch),
        )
    }
}
