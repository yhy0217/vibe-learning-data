package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.GetBrandProductsApiMetadataSetter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.GetBrandProductsRequest.RequestSource
import com.faire.scope.ActionLoggingMetadata
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_CATALOG_SIZE = 1234L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsGetBrandProductsApiMetadataSetterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var getBrandProductsApiMetadataSetter: GetBrandProductsApiMetadataSetter

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var actionLoggingMetadataProvider: ActionScoped<ActionLoggingMetadata>

    @Test
    fun `setMetadata sets the catalog size on the action logging metadata`() {
        actionScope.create(mapOf()).inScope {
            getBrandProductsApiMetadataSetter.setMetadata(
                brandCatalogSize = BRAND_CATALOG_SIZE,
                requestSource = RequestSource.BRAND_PORTAL_WEB,
            )
            assertMetadataIsEqualTo(key = "faire.brand.catalog_size", expected = BRAND_CATALOG_SIZE)
            assertMetadataIsEqualTo(key = "faire.brand_products.request_source", expected = "BRAND_PORTAL_WEB")
        }
    }

    @Test
    fun `setMetadata sets the request source on the action logging metadata`() {
        actionScope.create(mapOf()).inScope {
            getBrandProductsApiMetadataSetter.setMetadata(
                brandCatalogSize = BRAND_CATALOG_SIZE,
                requestSource = RequestSource.BULK_EXPORT,
            )
            assertMetadataIsEqualTo(key = "faire.brand_products.request_source", expected = "BULK_EXPORT")
        }
    }

    private fun assertMetadataIsEqualTo(key: String, expected: Any) {
        val metadata = actionLoggingMetadataProvider.get()
            .iterator()
            .asSequence()
            .findLast { it.key == key }

        assertThat(metadata).isNotNull()
        assertThat(metadata!!.value).isEqualTo(expected)
    }
}
