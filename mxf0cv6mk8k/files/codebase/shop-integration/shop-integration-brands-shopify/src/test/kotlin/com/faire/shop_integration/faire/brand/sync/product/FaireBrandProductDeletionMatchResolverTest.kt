package com.faire.shop_integration.faire.brand.sync.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireBrandProductDeletionMatchResolverTest {
    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()

    @Test
    fun `returns null when no Faire products are matched`() {
        val result = FaireBrandProductDeletionMatchResolver.resolve(
            matchedFaireProductTokens = setOf(),
            productToken = productToken,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `skips when another Faire product is still matched to the pos product`() {
        val result = FaireBrandProductDeletionMatchResolver.resolve(
            matchedFaireProductTokens = setOf(otherProductToken),
            productToken = productToken,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "Pos Product is still matched to other Faire products: [$otherProductToken]",
        )
    }

    @Test
    fun `retries later when this product's own option deletions have not replicated yet`() {
        val result = FaireBrandProductDeletionMatchResolver.resolve(
            matchedFaireProductTokens = setOf(productToken),
            productToken = productToken,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.message).isEqualTo(
            "Product $productToken is marked deleted but option deletions haven't been replicated yet",
        )
        assertThat(result.minRetryDelaySeconds).isEqualTo(TimeUnit.MINUTES.toSeconds(10).toInt())
    }

    @Test
    fun `prioritizes the other-matched-products skip over the retry-later outcome`() {
        val result = FaireBrandProductDeletionMatchResolver.resolve(
            matchedFaireProductTokens = setOf(productToken, otherProductToken),
            productToken = productToken,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "Pos Product is still matched to other Faire products: [$otherProductToken]",
        )
    }
}
