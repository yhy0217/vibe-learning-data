package com.faire.layout.brand_page.producers

import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer

internal data class BrandPageGridProductContainer(
    val productSurfaceContainer: ProductSurfaceContainer,
) {
    val productContainerDefinition: ProductContainerDefinition = ProductContainerDefinition(
        productSurfaceContainer = productSurfaceContainer,
        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
    )
}

internal object BrandPageGridProductContainerResolver {
    fun resolve(surface: Surface?): BrandPageGridProductContainer =
        when (surface) {
            Surface.SEARCH -> BrandPageGridProductContainer(
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS,
            )
            Surface.LANDING,
            Surface.CATEGORY_NAVIGATION,
            Surface.SURFACE_UNKNOWN,
            null,
            -> BrandPageGridProductContainer(
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
            )
        }
}
