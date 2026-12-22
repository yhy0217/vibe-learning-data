package com.faire.catalogs.brand_product_tags

import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.brand_product_tags.endpoint.CreateBrandProductTagApiHelper
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.product.ProductBuilder
import com.faire.proto.data.CreateBrandProductTagRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class CreateBrandProductTagApiHelperTest {
    @MiskTestModule
    private val module = CatalogsBuildersComponentTestModule

    @Inject
    private lateinit var createBrandProductTagApiHelper: CreateBrandProductTagApiHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        sessionDataProvider.setBrandUser(brandToken = brand.token)
    }

    @Test
    fun `throws not found when creating a tag for a non-existing product`() {
        assertThatThrownBy {
            createBrandProductTagApiHelper.createBrandProductTag(
                productToken = Token.generate(),
                brandToken = brand.token,
                request = CreateBrandProductTagRequest(tagNames = listOf("first-tag")),
            )
        }.isNotFound()
    }

    @Test
    fun `throws not found when creating a tag for a product the brand does not own`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherProduct = productBuilderProvider.get().build(otherBrand)

        assertThatThrownBy {
            createBrandProductTagApiHelper.createBrandProductTag(
                productToken = otherProduct.token!!.toToken(),
                brandToken = brand.token,
                request = CreateBrandProductTagRequest(tagNames = listOf("first-tag")),
            )
        }.isNotFound()
    }
}
