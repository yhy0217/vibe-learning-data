package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionImportTargetResolver.PendingVariant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val FIRST_PRODUCT_TOKEN = "p_first".toToken<PRODUCT>()
private val SECOND_PRODUCT_TOKEN = "p_second".toToken<PRODUCT>()

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionImportTargetResolverTest {
    @Test
    fun `five pending variants on one Faire product make it the target`() {
        val target = EntityResolutionImportTargetResolver.resolve(pendingVariants(FIRST_PRODUCT_TOKEN, count = 5))

        assertThat(target).isEqualTo(FIRST_PRODUCT_TOKEN)
    }

    @Test
    fun `four pending variants on one Faire product give no target`() {
        val target = EntityResolutionImportTargetResolver.resolve(pendingVariants(FIRST_PRODUCT_TOKEN, count = 4))

        assertThat(target).isNull()
    }

    @Test
    fun `no pending variants give no target`() {
        assertThat(EntityResolutionImportTargetResolver.resolve(listOf())).isNull()
    }

    @Test
    fun `the Faire product with the most pending variants is the target`() {
        val target = EntityResolutionImportTargetResolver.resolve(
            pendingVariants(FIRST_PRODUCT_TOKEN, count = 5) + pendingVariants(SECOND_PRODUCT_TOKEN, count = 6),
        )

        assertThat(target).isEqualTo(SECOND_PRODUCT_TOKEN)
    }

    @Test
    fun `the rule applies only when the Faire product with the most pending variants has five`() {
        val target = EntityResolutionImportTargetResolver.resolve(
            pendingVariants(FIRST_PRODUCT_TOKEN, count = 4) + pendingVariants(SECOND_PRODUCT_TOKEN, count = 3),
        )

        assertThat(target).isNull()
    }

    @Test
    fun `a tie is broken by the highest confidence score`() {
        val target = EntityResolutionImportTargetResolver.resolve(
            pendingVariants(FIRST_PRODUCT_TOKEN, count = 5, confidenceScore = 0.6) +
                pendingVariants(SECOND_PRODUCT_TOKEN, count = 4, confidenceScore = 0.6) +
                PendingVariant(SECOND_PRODUCT_TOKEN, confidenceScore = 0.7),
        )

        assertThat(target).isEqualTo(SECOND_PRODUCT_TOKEN)
    }

    private fun pendingVariants(
        faireProductToken: Token<PRODUCT>,
        count: Int,
        confidenceScore: Double = 0.6,
    ): List<PendingVariant> {
        return List(count) { PendingVariant(faireProductToken, confidenceScore) }
    }
}
