package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.producers.BrandPageGridProductContainerResolver.resolve
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridProductContainerResolverTest {
    @Test
    fun `landing uses brand page products`() {
        assertLandingContainer(resolve(Surface.LANDING))
    }

    @Test
    fun `category navigation uses brand page products`() {
        assertLandingContainer(resolve(Surface.CATEGORY_NAVIGATION))
    }

    @Test
    fun `unknown and null surfaces use brand page products`() {
        assertLandingContainer(resolve(Surface.SURFACE_UNKNOWN))
        assertLandingContainer(resolve(null))
    }

    @Test
    fun `search uses brand product search results`() {
        with(resolve(Surface.SEARCH)) {
            assertThat(productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS)
            assertThat(productContainerDefinition.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS)
            assertThat(productContainerDefinition.productContainerVariant)
                .isEqualTo(ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }

    /**
     * The web SDUI client casts `ComponentLoggingData.componentName` straight to a
     * [ProductTileScreenContainer] to populate the `containerContext` param on every legacy
     * `product_tile-*` event, and downstream real-time metrics drop events whose
     * `containerContext` is not a known screen container. Every container this resolver returns
     * must therefore share a name with a [ProductTileScreenContainer] value.
     */
    @Test
    fun `every resolved container name is a valid product tile screen container`() {
        val validScreenContainerNames = ProductTileScreenContainer.entries.map { it.name }
        val surfaces: List<Surface?> = Surface.entries + listOf(null)

        for (surface in surfaces) {
            val containerName = resolve(surface).productSurfaceContainer.name
            assertThat(validScreenContainerNames)
                .describedAs("containerContext for surface $surface")
                .contains(containerName)
        }
    }

    private fun assertLandingContainer(container: BrandPageGridProductContainer) {
        with(container) {
            assertThat(productSurfaceContainer).isEqualTo(ProductSurfaceContainer.BRAND_PAGE_PRODUCTS)
            assertThat(productContainerDefinition.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.BRAND_PAGE_PRODUCTS)
            assertThat(productContainerDefinition.productContainerVariant)
                .isEqualTo(ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }
}
