package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductBrandAvailabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionOrderabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductOrderabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductStatesData
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.search.indexer.calculators.service.CoreIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCoreDataCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.ProductOptionFulfillmentStrategyReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductCoreDataCalculatorTest {
    private val session: ReadSession = mockk()
    private val fulfillmentStrategyReader: ProductOptionFulfillmentStrategyReader = mockk()
    private val calculator = IndexedProductCoreDataCalculator(fulfillmentStrategyReader)

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `core data fields are mapped from the product`() {
        val createdAt = DateTime(2024, 1, 1, 0, 0)
        val updatedAt = DateTime(2024, 1, 2, 0, 0)
        val expectedShipDateTime = DateTime(2024, 2, 1, 0, 0)
        val productTaxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()
        val dbProduct = mockProduct(
            name = "Test Hat",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            createdAt = createdAt,
            updatedAt = updatedAt,
            preorderable = true,
            expectedShipDate = expectedShipDateTime,
            taxonomyTypeToken = productTaxonomyTypeToken,
        )

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        with(result) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(name).isEqualTo("Test Hat")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(brandToken).isEqualTo(this@IndexedProductCoreDataCalculatorTest.brandToken.id)
            assertThat(productCreatedAt).isEqualTo(createdAt.millis)
            assertThat(productUpdatedAt).isEqualTo(updatedAt.millis)
            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(expectedShipDateTime.millis)
            assertThat(taxonomyTypeToken).isEqualTo(productTaxonomyTypeToken.id)
        }
    }

    @Test
    fun `backorderable is true when the product has a backordered-until date`() {
        val dbProduct = mockProduct(backorderedUntilDate = DateTime(2016, 1, 31, 0, 0))

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.backorderable).isTrue()
    }

    @Test
    fun `backorderable is false when the product has no backordered-until date`() {
        val dbProduct = mockProduct(backorderedUntilDate = null)

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.backorderable).isFalse()
    }

    @Test
    fun `allowSalesWhenOutOfStock is mapped from the product's brand availability`() {
        val dbProduct = mockProduct(allowSalesWhenOutOfStock = true)

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.allowSalesWhenOutOfStock).isTrue()
    }

    @Test
    fun `hasPreorderOption is true when a non-deleted option is a preorder option on a non-preorderable product`() {
        val dbProduct = mockProduct(
            preorderable = false,
            options = listOf(
                mockOption(token = Token.generate<PRODUCT_OPTION>()),
                mockOption(token = Token.generate<PRODUCT_OPTION>(), preorder = true),
            ),
        )

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.preorderable).isFalse()
        assertThat(result.hasPreorderOption).isTrue()
    }

    @Test
    fun `hasPreorderOption is false when no non-deleted option is a preorder option`() {
        val dbProduct = mockProduct(options = listOf(mockOption(token = Token.generate<PRODUCT_OPTION>())))

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.hasPreorderOption).isFalse()
    }

    @Test
    fun `hasActiveCustomizations is true when the product has an active customization`() {
        val dbProduct = mockProduct(activeCustomizationsCount = 1)

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.hasActiveCustomizations).isTrue()
    }

    @Test
    fun `perStyleMinOrderQuantity is mapped from the product's orderability`() {
        val dbProduct = mockProduct(perStyleMinOrderQuantity = 3L)

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.perStyleMinOrderQuantity).isEqualTo(3L)
    }

    @Test
    fun `perStyleMinOrderQuantity is 0L when not set`() {
        val dbProduct = mockProduct(perStyleMinOrderQuantity = 0L)

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.perStyleMinOrderQuantity).isEqualTo(0L)
    }

    @Test
    fun `option shipping window fields are mapped from the option's orderability`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val expectedShipDateTime = DateTime(2024, 3, 1, 0, 0)
        val dbProduct = mockProduct(
            options = listOf(
                mockOption(
                    token = optionToken,
                    expectedShipDate = expectedShipDateTime,
                    expectedShipWindowDays = 14,
                ),
            ),
        )

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        with(result.options.single()) {
            assertThat(expectedShipDate).isEqualTo(expectedShipDateTime.millis)
            assertThat(expectedShipWindowDays).isEqualTo(14)
        }
    }

    @Test
    fun `product options are mapped with their name and sku`() {
        val redOptionToken = Token.generate<PRODUCT_OPTION>()
        val greenOptionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = mockProduct(
            options = listOf(
                mockOption(token = redOptionToken, name = "Red", brandCode = "SKU_001"),
                mockOption(token = greenOptionToken, name = "Green", brandCode = "SKU_002"),
            ),
        )

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        with(result.options.single { it.token == redOptionToken.id }) {
            assertThat(name).isEqualTo("Red")
            assertThat(sku).isEqualTo("SKU_001")
        }
        with(result.options.single { it.token == greenOptionToken.id }) {
            assertThat(name).isEqualTo("Green")
            assertThat(sku).isEqualTo("SKU_002")
        }
    }

    @Test
    fun `deleted options are excluded because calculate relies on getNonDeletedOptions`() {
        val remainingOptionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = mockProduct(options = listOf(mockOption(token = remainingOptionToken)))

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.options.single().token).isEqualTo(remainingOptionToken.id)
    }

    @Test
    fun `option fulfillment strategy defaults to FULFILLED_BY_BRAND`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = mockProduct(options = listOf(mockOption(token = optionToken)))

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.options.single().fulfillmentStrategy).isEqualTo(FULFILLED_BY_BRAND.name)
    }

    @Test
    fun `option fulfillment strategy reflects what the reader returns per option`() {
        val fulfilledByFaireOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfilledByBrandOptionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = mockProduct(
            options = listOf(
                mockOption(token = fulfilledByFaireOptionToken),
                mockOption(token = fulfilledByBrandOptionToken),
            ),
            fulfillmentStrategyByOptionToken = mapOf(
                fulfilledByFaireOptionToken to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                fulfilledByBrandOptionToken to FULFILLED_BY_BRAND,
            ),
        )

        val result = calculator.calculate(session, dbProduct) as CoreIndexableUpdateProduct

        assertThat(result.options.single { it.token == fulfilledByFaireOptionToken.id }.fulfillmentStrategy)
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE.name)
        assertThat(result.options.single { it.token == fulfilledByBrandOptionToken.id }.fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_BRAND.name)
    }

    /**
     * Builds a mocked product and stubs [fulfillmentStrategyReader] for [options]' tokens. Defaults every option to
     * [FULFILLED_BY_BRAND] unless overridden in [fulfillmentStrategyByOptionToken].
     */
    private fun mockProduct(
        session: ReadSession = this.session,
        name: String = "Some Product",
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        state: Product.State = Product.State.FOR_SALE,
        createdAt: DateTime = DateTime(2024, 1, 1, 0, 0),
        updatedAt: DateTime = DateTime(2024, 1, 1, 0, 0),
        preorderable: Boolean = false,
        backorderedUntilDate: DateTime? = null,
        allowSalesWhenOutOfStock: Boolean = false,
        expectedShipDate: DateTime? = null,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        activeCustomizationsCount: Int = 0,
        perStyleMinOrderQuantity: Long = 0L,
        options: List<DbCatalogProductOption> = listOf(),
        fulfillmentStrategyByOptionToken: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> = mapOf(),
    ): DbCatalogProduct {
        val optionTokens = options.map { it.token }
        every {
            fulfillmentStrategyReader.findStrategyByOptionTokens(session, optionTokens)
        } returns optionTokens.associateWith { fulfillmentStrategyByOptionToken[it] ?: FULFILLED_BY_BRAND }

        val dbBrand = mockk<DbCatalogBrand>(relaxed = true) {
            every { token } returns brandToken
        }
        val states = mockk<DbCatalogProductStatesData>(relaxed = true) {
            every { this@mockk.lifecycleState } returns lifecycleState
            every { this@mockk.state } returns state
            every { this@mockk.backorderedUntilDate } returns backorderedUntilDate
        }
        val brandAvailability = mockk<DbCatalogProductBrandAvailabilityData>(relaxed = true) {
            every { this@mockk.allowSalesWhenOutOfStock } returns allowSalesWhenOutOfStock
        }
        val orderability = mockk<DbCatalogProductOrderabilityData>(relaxed = true) {
            every { isPreorderable } returns preorderable
            every { this@mockk.expectedShipDate } returns expectedShipDate
            every { this@mockk.perStyleMinOrderQuantity } returns Quantity(perStyleMinOrderQuantity)
        }

        return mockk(relaxed = true) {
            every { token } returns productToken
            every { brand } returns dbBrand
            every { getUntranslatedName() } returns name
            every { this@mockk.createdAt } returns createdAt
            every { this@mockk.updatedAt } returns updatedAt
            every { this@mockk.states } returns states
            every { this@mockk.brandAvailability } returns brandAvailability
            every { this@mockk.orderability } returns orderability
            every { this@mockk.taxonomyTypeToken } returns taxonomyTypeToken
            every { getActiveCustomizations() } returns List(activeCustomizationsCount) { mockk(relaxed = true) }
            every { getNonDeletedOptions() } returns options
        }
    }

    private fun mockOption(
        token: Token<PRODUCT_OPTION>,
        name: String = "Some Option",
        brandCode: String? = null,
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
        preorder: Boolean = false,
    ) = mockk<DbCatalogProductOption>(relaxed = true) {
        val orderability = mockk<DbCatalogProductOptionOrderabilityData>(relaxed = true) {
            every { this@mockk.expectedShipDate } returns expectedShipDate
            every { this@mockk.expectedShipWindowDays } returns expectedShipWindowDays
            every { isPreorder() } returns preorder
        }

        every { this@mockk.token } returns token
        every { getUntranslatedName() } returns name
        every { this@mockk.brandCode } returns brandCode
        every { this@mockk.orderability } returns orderability
    }
}
