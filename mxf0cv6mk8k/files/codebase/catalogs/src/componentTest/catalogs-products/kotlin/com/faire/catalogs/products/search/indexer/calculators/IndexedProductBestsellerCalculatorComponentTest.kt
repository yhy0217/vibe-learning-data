package com.faire.catalogs.products.search.indexer.calculators

import com.faire.badges.BadgeTestUtils
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.BestsellerUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductBestsellerCalculator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.badges.Badge.BadgeType
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductBestsellerCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(FakeAmazonDynamoDbModule(useRealDynamo = false))
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductBestsellerCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductBestsellerCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var bestsellerCalculator: IndexedProductBestsellerCalculator

    @Inject
    private lateinit var badgeTestUtils: BadgeTestUtils

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `bestseller status is calculated correctly when product has BRAND_BESTSELLER badge`() {
        val productToken = buildProduct()

        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(BadgeType.BRAND_BESTSELLER)))

        with(calculate(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isBrandBestseller).isTrue()
        }
    }

    @Test
    fun `bestseller status is false when product has no badges`() {
        val productToken = buildProduct()

        with(calculate(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isBrandBestseller).isFalse()
        }
    }

    @Test
    fun `bestseller status is false when product has other badges but not BRAND_BESTSELLER`() {
        val productToken = buildProduct()

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(productToken to listOf(BadgeType.NEW_BADGE, BadgeType.PREORDER)),
        )

        with(calculate(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isBrandBestseller).isFalse()
        }
    }

    @Test
    fun `bestseller status is true when product has BRAND_BESTSELLER among other badges`() {
        val productToken = buildProduct()

        val badges = listOf(BadgeType.NEW_BADGE, BadgeType.BRAND_BESTSELLER, BadgeType.PREORDER)
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to badges))

        with(calculate(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isBrandBestseller).isTrue()
        }
    }

    @Test
    fun `bestseller status updates correctly when badge changes`() {
        val productToken = buildProduct()

        assertThat(calculate(productToken).isBrandBestseller).isFalse()

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(productToken to listOf(BadgeType.BRAND_BESTSELLER)),
        )

        with(calculate(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isBrandBestseller).isTrue()
        }
    }

    @Test
    fun `bestseller status works correctly for multiple products`() {
        val token1 = buildProduct()
        val token2 = buildProduct()
        val token3 = buildProduct()

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(
                token1 to listOf(BadgeType.BRAND_BESTSELLER),
                token2 to listOf(BadgeType.BRAND_BESTSELLER),
            ),
        )

        bestsellerCalculator.initializeBatchBeforeCalculation(listOf(token1, token2, token3))

        assertThat(calculateWithoutReinitializing(token1).isBrandBestseller).isTrue()
        assertThat(calculateWithoutReinitializing(token2).isBrandBestseller).isTrue()
        assertThat(calculateWithoutReinitializing(token3).isBrandBestseller).isFalse()
    }

    private fun buildProduct(): Token<PRODUCT> =
        productBuilderProvider.get().setName("Test Product").build(brand).token!!.toToken()

    private fun calculate(productToken: Token<PRODUCT>): BestsellerUpdateProduct {
        bestsellerCalculator.initializeBatchBeforeCalculation(listOf(productToken))
        return calculateWithoutReinitializing(productToken)
    }

    private fun calculateWithoutReinitializing(productToken: Token<PRODUCT>): BestsellerUpdateProduct =
        transactor.callPrimaryReadOnly { session ->
            bestsellerCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
        }
}
