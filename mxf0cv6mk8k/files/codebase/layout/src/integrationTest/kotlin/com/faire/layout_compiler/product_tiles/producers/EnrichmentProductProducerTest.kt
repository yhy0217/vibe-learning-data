package com.faire.layout_compiler.product_tiles.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.EnrichmentProduct
import com.faire.enrichment.products.EnrichmentProductVariationData
import com.faire.enrichment.products.producers.EnrichmentProductProducer
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductBuilder.Companion.randomImageUrl
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class EnrichmentProductProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var enrichmentProductProducer: EnrichmentProductProducer

    private lateinit var brand: BrandEvent
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(initialProductCount = 0)
    }

    @Test
    fun `enriched product sets suggestedHeroImage to null`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = "i_3dbn6u6rcv",
                    type = Image.Type.HERO,
                    url = randomImageUrl(),
                ),
            ),
        )

        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        with(getEnrichedProduct(product, swatchData)) {
            assertThat(token).isEqualTo(product.token)
            assertThat(brandToken).isEqualTo(product.brandToken)
            assertThat(productState).isEqualTo(product.state)
            assertThat(suggestedHeroImage).isNull()
        }
    }

    private fun getEnrichedProduct(
        productEvent: ProductEvent,
        optionCountByVariationTypeAndSwatchImages: Map<Token<TokenType.PRODUCT>, EnrichmentProductVariationData>,
    ): EnrichmentProduct {
        val product = testSetupHelper.getLayoutProduct(productEvent)
        val enrichedProducts = enrichmentProductProducer.produces(listOf(product), optionCountByVariationTypeAndSwatchImages, mapOf(), null)
        assertThat(enrichedProducts).hasSize(1)
        return enrichedProducts.first()
    }
}
