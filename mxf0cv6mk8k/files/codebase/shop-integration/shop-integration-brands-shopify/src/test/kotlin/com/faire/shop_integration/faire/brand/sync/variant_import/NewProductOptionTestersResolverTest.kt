package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState
import com.faire.retailers.internal_service.InternalProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class NewProductOptionTestersResolverTest {
    @Test
    fun `new options offer testers when every published option offers testers`() {
        val options = listOf(faireOption(hasTesters = true), faireOption(hasTesters = true))

        assertThat(NewProductOptionTestersResolver.resolve(options)).isTrue()
    }

    @Test
    fun `new options do not offer testers when only some published options offer testers`() {
        val options = listOf(faireOption(hasTesters = true), faireOption(hasTesters = false))

        assertThat(NewProductOptionTestersResolver.resolve(options)).isFalse()
    }

    @Test
    fun `new options do not offer testers when a published option has no testers value`() {
        val options = listOf(faireOption(hasTesters = true), faireOption(hasTesters = null))

        assertThat(NewProductOptionTestersResolver.resolve(options)).isFalse()
    }

    @Test
    fun `unpublished and soft deleted options without testers are ignored`() {
        val options = listOf(
            faireOption(hasTesters = true),
            faireOption(hasTesters = false, lifecycleState = LifecycleState.UNPUBLISHED),
            faireOption(hasTesters = false, lifecycleState = LifecycleState.SOFT_DELETED),
        )

        assertThat(NewProductOptionTestersResolver.resolve(options)).isTrue()
    }

    @Test
    fun `new options do not offer testers when the product has no published options`() {
        val options = listOf(faireOption(hasTesters = true, lifecycleState = LifecycleState.UNPUBLISHED))

        assertThat(NewProductOptionTestersResolver.resolve(options)).isFalse()
    }

    private fun faireOption(
        hasTesters: Boolean?,
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
    ): InternalProductOption {
        return InternalProductOption(hasTesters = hasTesters, lifecycleState = lifecycleState)
    }
}
