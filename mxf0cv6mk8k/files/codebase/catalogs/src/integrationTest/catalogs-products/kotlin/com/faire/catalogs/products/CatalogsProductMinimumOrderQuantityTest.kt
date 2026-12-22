package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductMinimumOrderQuantityTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var taxonomyType: TaxonomyType

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        taxonomyType = serviceEventFixture.fakeTaxonomyType()
    }

    @Test
    fun `create DRAFT products with min order quantity`() {
        val productTemplate = createSimpleProductTemplate()

        // Verify default min order quantity on a DRAFT is 0
        val product1 = productTemplate.copy(lifecycleState = Product.LifecycleState.DRAFT)
        val createdProduct1 = brandUser.createProduct(product1)
        assertThat(createdProduct1.product!!.minOrderQuantity).isEqualTo(0)

        // Verify specifying order quantity overrides default
        val product2 =
            productTemplate.copy(
                lifecycleState = Product.LifecycleState.DRAFT,
                unitMultiplier = 6L,
                minOrderQuantity = 36L,
            )
        val createdProduct2 = brandUser.createProduct(product2)
        assertThat(createdProduct2.product!!.minOrderQuantity).isEqualTo(36L)
    }

    @Test
    fun `create PUBLISHED products with min order quantity`() {
        val productTemplate = createSimpleProductTemplate()

        // Verify default min order quantity on PUBLISHED is 0
        val createdProduct1 = brandUser.createProduct(
            productTemplate.copy(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                unitMultiplier = 3,
                minOrderQuantity = null,
            ),
        )
        assertThat(createdProduct1.product!!.minOrderQuantity).isEqualTo(0)

        // Verify specifying min order quantity overrides default
        val createdProduct2 = brandUser.createProduct(
            productTemplate.copy(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                unitMultiplier = 3,
                minOrderQuantity = 6,
            ),
        )
        assertThat(createdProduct2.product!!.minOrderQuantity).isEqualTo(6L)
    }

    private fun createSimpleProductTemplate(): Product {
        val image = brandUser.uploadImage()
        val optionPrice = ProductOption.Price(
            wholesalePrice = moneyOf(2_00, CurrencyUnit.USD),
            retailPrice = moneyOf(4_00, CurrencyUnit.USD),
            geoConstraint = GeoConstraint(ISO3166Alpha3.USA),
        )
        val optionTemplate = ProductOption(
            prices = listOf(optionPrice),
        )
        return Product(
            brandToken = brand.token.id,
            name = "MOQ product",
            description = "MOQ product",
            images = listOf(image),
            variationMap = ProductVariationMap(entries = listOf()),
            options = listOf(optionTemplate),
            taxonomyType = taxonomyType,
        )
    }
}
