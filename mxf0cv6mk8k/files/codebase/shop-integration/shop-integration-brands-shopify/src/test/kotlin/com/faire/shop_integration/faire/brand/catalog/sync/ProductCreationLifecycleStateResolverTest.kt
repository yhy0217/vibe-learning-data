package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PRODUCT_CREATION_LIFECYCLE_STATE_UNKNOWN
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductCreationLifecycleStateResolverTest {
    @Test
    fun `resolves to draft when the brand imports products as draft`() {
        assertThat(ProductCreationLifecycleStateResolver.resolve(importProductsToFaireAs = DRAFT, hasMissingRequiredInfo = false))
            .isEqualTo(DRAFT)
    }

    @Test
    fun `resolves to draft when the brand imports products as draft even if required info is missing`() {
        assertThat(ProductCreationLifecycleStateResolver.resolve(importProductsToFaireAs = DRAFT, hasMissingRequiredInfo = true))
            .isEqualTo(DRAFT)
    }

    @Test
    fun `resolves to published when the brand imports products as published and no required info is missing`() {
        assertThat(ProductCreationLifecycleStateResolver.resolve(importProductsToFaireAs = PUBLISHED, hasMissingRequiredInfo = false))
            .isEqualTo(PUBLISHED)
    }

    @Test
    fun `falls back to draft when the brand imports products as published but required info is missing`() {
        assertThat(ProductCreationLifecycleStateResolver.resolve(importProductsToFaireAs = PUBLISHED, hasMissingRequiredInfo = true))
            .isEqualTo(DRAFT)
    }

    @Test
    fun `throws when the import lifecycle state is unknown`() {
        assertThatThrownBy {
            ProductCreationLifecycleStateResolver.resolve(
                importProductsToFaireAs = PRODUCT_CREATION_LIFECYCLE_STATE_UNKNOWN,
                hasMissingRequiredInfo = false,
            )
        }.isIllegalStateException("Unknown product creation lifecycle state")
    }
}
