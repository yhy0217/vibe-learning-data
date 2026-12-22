package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.taxonomy.DbTaxonomyType
import com.faire.taxonomy.TaxonomyTypeDbSeeder
import com.faire.taxonomy.TaxonomyTypeSeed
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.asserts.containsExactly
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SEASON_START = DateTime.parse("2024-01-01T00:00:00Z")
private val SEASON_END = DateTime.parse("2024-12-31T23:59:59Z")
private val SEASON_SHIP_DATE = DateTime.parse("2024-06-01T00:00:00Z")
private val FIRST_PURCHASABLE_AT = DateTime.parse("2024-01-01T00:00:00Z")
private val OTHER_TAXONOMY_TYPE = TaxonomyTypeSeed(name = "Shoes", cleanName = "shoes")

@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
internal class BackendProductQueriesTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(TestBackendProductEventConsumerModule)
        .withEntities(DbBrand::class, DbBackendProduct::class, DbBackendProductOption::class, DbTaxonomyType::class)
        .addModules(BackendDbInfraTestModule)
        .buildMiskTestModule(BackendProductQueriesTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeDbSeeder: TaxonomyTypeDbSeeder

    private lateinit var product1Token: Token<PRODUCT>
    private lateinit var product2Token: Token<PRODUCT>
    private lateinit var product3Token: Token<PRODUCT>
    private lateinit var productTokens: Set<Token<PRODUCT>>
    private lateinit var product1Options: Set<Token<PRODUCT_OPTION>>
    private lateinit var product2Options: Set<Token<PRODUCT_OPTION>>
    private lateinit var product3Options: Set<Token<PRODUCT_OPTION>>
    private var totalOptionCount: Int = 0

    @BeforeEach
    fun setUp() {
        val brandToken = brandDbSeeder.seed()
        product1Token = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        product2Token = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        product3Token = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        product1Options = setOf(
            serviceEventFixture.createProductOption(
                brandToken = brandToken,
                productToken = product1Token,
                name = "Default Option",
            ).token,
        )
        product2Options = (1..2).mapToSet {
            serviceEventFixture.createProductOption(
                brandToken = brandToken,
                productToken = product2Token,
                name = "Default Option",
            ).token
        }
        product3Options = (1..3).mapToSet {
            serviceEventFixture.createProductOption(
                brandToken = brandToken,
                productToken = product3Token,
                name = "Default Option",
            ).token
        }
        productTokens = setOf(product1Token, product2Token, product3Token)
        totalOptionCount = product1Options.size + product2Options.size + product3Options.size
    }

    @Test
    fun `getProductOptionTokensForProducts verify pagination smaller than total options`() {
        val tokenMap = transactor.callReplicaReadOnly { session ->
            ProductQueries.getProductOptionTokensForProducts(
                session = session,
                productTokens = productTokens,
                tokensPageSize = totalOptionCount / 3,
            )
        }

        assertThat(tokenMap).containsExactly(
            product1Token to product1Options,
            product2Token to product2Options,
            product3Token to product3Options,
        )
    }

    @Test
    fun `getProductOptionTokensForProducts verify pagination single page`() {
        val tokenMap = transactor.callReplicaReadOnly { session ->
            ProductQueries.getProductOptionTokensForProducts(
                session = session,
                productTokens = productTokens,
                tokensPageSize = 2 * totalOptionCount,
            )
        }

        assertThat(tokenMap).containsExactly(
            product1Token to product1Options,
            product2Token to product2Options,
            product3Token to product3Options,
        )
    }

    @Test
    fun `getUnitMultipliersByOptionTokens returns configured value and zero for unconfigured`() {
        val brandToken = brandDbSeeder.seed()
        val configuredOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = serviceEventFixture.createProduct(
                brandToken = brandToken,
                unitMultiplier = 12L,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
            ).token,
            name = "Default Option",
        ).token
        val unconfiguredOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = serviceEventFixture.createProduct(
                brandToken = brandToken,
                unitMultiplier = 0L,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
            ).token,
            name = "Default Option",
        ).token

        val unitMultipliers = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.getUnitMultipliersByOptionTokens(
                session = session,
                productOptionTokens = setOf(configuredOptionToken, unconfiguredOptionToken),
            )
        }

        assertThat(unitMultipliers).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                configuredOptionToken to 12L,
                unconfiguredOptionToken to 0L,
            ),
        )
    }

    @Test
    fun `getUnitMultipliersByOptionTokens returns values for multiple tokens in one call`() {
        val brandToken = brandDbSeeder.seed()
        val configuredOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = serviceEventFixture.createProduct(
                brandToken = brandToken,
                unitMultiplier = 12L,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
            ).token,
            name = "Default Option",
        ).token
        val unconfiguredOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = serviceEventFixture.createProduct(
                brandToken = brandToken,
                unitMultiplier = 0L,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
            ).token,
            name = "Default Option",
        ).token
        val secondConfiguredOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = serviceEventFixture.createProduct(
                brandToken = brandToken,
                unitMultiplier = 6L,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
            ).token,
            name = "Default Option",
        ).token

        val unitMultipliers = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.getUnitMultipliersByOptionTokens(
                session = session,
                productOptionTokens = setOf(
                    configuredOptionToken,
                    unconfiguredOptionToken,
                    secondConfiguredOptionToken,
                ),
            )
        }

        assertThat(unitMultipliers).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                configuredOptionToken to 12L,
                unconfiguredOptionToken to 0L,
                secondConfiguredOptionToken to 6L,
            ),
        )
    }

    @Test
    fun `getUnitMultipliersByOptionTokens returns empty map for empty input`() {
        val unitMultipliers = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.getUnitMultipliersByOptionTokens(
                session = session,
                productOptionTokens = setOf(),
            )
        }

        assertThat(unitMultipliers).isEmpty()
    }

    @Test
    fun `findSeasonalProductTokensByBrandTokenForRetailer returns matching preorder products`() {
        val brandToken = brandDbSeeder.seed()
        val taxonomyTypeToken = taxonomyTypeDbSeeder.seed().token
        val seasonalProduct1 = seedSeasonalPreorderProduct(brandToken, taxonomyTypeToken)
        val seasonalProduct2 = seedSeasonalPreorderProduct(brandToken, taxonomyTypeToken)

        val result = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.findSeasonalProductTokensByBrandTokenForRetailer(
                session = session,
                brandToken = brandToken,
                start = SEASON_START,
                end = SEASON_END,
                maxResults = 10,
                taxonomyTypeTokens = setOf(taxonomyTypeToken),
                excludeProductToken = null,
            )
        }

        assertThat(result).containsExactlyInAnyOrder(seasonalProduct1, seasonalProduct2)
    }

    @Test
    fun `findSeasonalProductTokensByBrandTokenForRetailer excludes the excluded product token`() {
        val brandToken = brandDbSeeder.seed()
        val taxonomyTypeToken = taxonomyTypeDbSeeder.seed().token
        val excludedProduct = seedSeasonalPreorderProduct(brandToken, taxonomyTypeToken)
        val keptProduct = seedSeasonalPreorderProduct(brandToken, taxonomyTypeToken)

        val result = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.findSeasonalProductTokensByBrandTokenForRetailer(
                session = session,
                brandToken = brandToken,
                start = SEASON_START,
                end = SEASON_END,
                maxResults = 10,
                taxonomyTypeTokens = setOf(taxonomyTypeToken),
                excludeProductToken = excludedProduct,
            )
        }

        assertThat(result).containsExactly(keptProduct)
    }

    @Test
    fun `findAllPublishedBrandProducts returns only published products`() {
        val brandToken = brandDbSeeder.seed()
        val publishedForSale = seedProduct(brandToken)
        val publishedNotForSale = seedProduct(brandToken, saleState = Product.State.NOT_FOR_SALE)
        seedProduct(
            brandToken,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            saleState = Product.State.NOT_FOR_SALE,
        )
        seedProduct(brandToken, lifecycleState = Product.LifecycleState.DRAFT, saleState = Product.State.NOT_FOR_SALE)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findAllPublishedBrandProducts(session, brandToken, forSaleOnly = false)
        }

        assertThat(result).containsExactlyInAnyOrder(publishedForSale, publishedNotForSale)
    }

    @Test
    fun `findAllPublishedBrandProducts with forSaleOnly excludes not-for-sale products`() {
        val brandToken = brandDbSeeder.seed()
        val forSale = seedProduct(brandToken)
        seedProduct(brandToken, saleState = Product.State.NOT_FOR_SALE)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findAllPublishedBrandProducts(session, brandToken, forSaleOnly = true)
        }

        assertThat(result).containsExactly(forSale)
    }

    @Test
    fun `findAllPublishedBrandProducts with forSaleOnly excludes products of inactive brands`() {
        val inactiveBrandToken = brandDbSeeder.seed(active = false)
        val product = seedProduct(inactiveBrandToken)

        val (forSaleOnlyResult, allResult) = transactor.callReplicaReadOnly { session ->
            ProductQueries.findAllPublishedBrandProducts(session, inactiveBrandToken, forSaleOnly = true) to
                ProductQueries.findAllPublishedBrandProducts(session, inactiveBrandToken, forSaleOnly = false)
        }

        assertThat(forSaleOnlyResult).isEmpty()
        assertThat(allResult).containsExactly(product)
    }

    @Test
    fun `findAllPublishedBrandProducts caps results at maxResults`() {
        val brandToken = brandDbSeeder.seed()
        val products = (1..3).map { seedProduct(brandToken) }

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findAllPublishedBrandProducts(session, brandToken, forSaleOnly = true, maxResults = 2)
        }

        assertThat(result).hasSize(2)
        assertThat(products).containsAll(result)
    }

    @Test
    fun `findByBrandToken returns published and unpublished products`() {
        val brandToken = brandDbSeeder.seed()
        val published = seedProduct(brandToken)
        val unpublished = seedProduct(
            brandToken,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            saleState = Product.State.NOT_FOR_SALE,
        )
        seedProduct(brandToken, lifecycleState = Product.LifecycleState.DRAFT, saleState = Product.State.NOT_FOR_SALE)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findByBrandToken(session, brandToken, forSaleOnly = false).map { it.token }
        }

        assertThat(result).containsExactlyInAnyOrder(published, unpublished)
    }

    @Test
    fun `findByBrandToken with forSaleOnly excludes not-for-sale products and inactive brands`() {
        val brandToken = brandDbSeeder.seed()
        val forSale = seedProduct(brandToken)
        seedProduct(brandToken, saleState = Product.State.NOT_FOR_SALE)
        val inactiveBrandToken = brandDbSeeder.seed(active = false)
        seedProduct(inactiveBrandToken)

        val (activeBrandResult, inactiveBrandResult) = transactor.callReplicaReadOnly { session ->
            ProductQueries.findByBrandToken(session, brandToken, forSaleOnly = true).map { it.token } to
                ProductQueries.findByBrandToken(session, inactiveBrandToken, forSaleOnly = true).map { it.token }
        }

        assertThat(activeBrandResult).containsExactly(forSale)
        assertThat(inactiveBrandResult).isEmpty()
    }

    @Test
    fun `findByBrandToken with filterPreorderable excludes preorderable products`() {
        val brandToken = brandDbSeeder.seed()
        val notPreorderable = seedProduct(brandToken)
        seedProduct(brandToken, isPreorderable = true)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                forSaleOnly = true,
                filterPreorderable = true,
            ).map { it.token }
        }

        assertThat(result).containsExactly(notPreorderable)
    }

    @Test
    fun `findProductTokensByBrandTokens groups retailer-visible products by brand`() {
        val brandToken1 = brandDbSeeder.seed()
        val brandToken2 = brandDbSeeder.seed()
        val brand1Published = seedProduct(brandToken1)
        val brand1Unpublished = seedProduct(
            brandToken1,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            saleState = Product.State.NOT_FOR_SALE,
        )
        seedProduct(brandToken1, lifecycleState = Product.LifecycleState.DRAFT, saleState = Product.State.NOT_FOR_SALE)
        val brand2Published = seedProduct(brandToken2)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokens(
                session = session,
                brandTokens = listOf(brandToken1, brandToken2),
                forSaleOnly = false,
            )
        }

        assertThat(result.mapValues { it.value.toSet() }).isEqualTo(
            mapOf(
                brandToken1 to setOf(brand1Published, brand1Unpublished),
                brandToken2 to setOf(brand2Published),
            ),
        )
    }

    @Test
    fun `findProductTokensByBrandTokens with forSaleOnly excludes not-for-sale products and inactive brands`() {
        val brandToken = brandDbSeeder.seed()
        val inactiveBrandToken = brandDbSeeder.seed(active = false)
        val forSale = seedProduct(brandToken)
        seedProduct(brandToken, saleState = Product.State.NOT_FOR_SALE)
        seedProduct(inactiveBrandToken)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokens(
                session = session,
                brandTokens = listOf(brandToken, inactiveBrandToken),
                forSaleOnly = true,
            )
        }

        assertThat(result).isEqualTo(mapOf(brandToken to listOf(forSale)))
    }

    @Test
    fun `findProductTokensByBrandTokens excludes restricted taxonomy types but keeps untyped products`() {
        val brandToken = brandDbSeeder.seed()
        val restrictedTaxonomyTypeToken = taxonomyTypeDbSeeder.seed().token
        val allowedTaxonomyTypeToken = taxonomyTypeDbSeeder.seed(OTHER_TAXONOMY_TYPE).token
        seedProduct(brandToken, taxonomyTypeToken = restrictedTaxonomyTypeToken)
        val allowed = seedProduct(brandToken, taxonomyTypeToken = allowedTaxonomyTypeToken)
        val untyped = seedProduct(brandToken)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokens(
                session = session,
                brandTokens = listOf(brandToken),
                forSaleOnly = true,
                excludedTaxonomyTypeTokens = setOf(restrictedTaxonomyTypeToken),
            )
        }

        assertThat(result.getValue(brandToken)).containsExactlyInAnyOrder(allowed, untyped)
    }

    @Test
    fun `findProductTokensByBrandTokens applies maxResults after ordering by ascending newScore`() {
        val brandToken = brandDbSeeder.seed()
        seedProduct(brandToken, score = 30L)
        val lowestScore = seedProduct(brandToken, score = 10L)
        val middleScore = seedProduct(brandToken, score = 20L)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokens(
                session = session,
                brandTokens = listOf(brandToken),
                forSaleOnly = true,
                maxResults = 2,
                sort = ProductSort.NEW_SCORE_ASC,
            )
        }

        assertThat(result.getValue(brandToken)).containsExactly(lowestScore, middleScore)
    }

    @Test
    fun `findProductTokensByBrandTokens applies maxResults after ordering by descending firstPurchasableAt`() {
        val brandToken = brandDbSeeder.seed()
        seedProduct(brandToken, firstPurchasableAt = FIRST_PURCHASABLE_AT)
        val newest = seedProduct(brandToken, firstPurchasableAt = FIRST_PURCHASABLE_AT.plusDays(2))
        val middle = seedProduct(brandToken, firstPurchasableAt = FIRST_PURCHASABLE_AT.plusDays(1))

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokens(
                session = session,
                brandTokens = listOf(brandToken),
                forSaleOnly = true,
                maxResults = 2,
                sort = ProductSort.FIRST_PURCHASABLE_AT_DESC,
            )
        }

        assertThat(result.getValue(brandToken)).containsExactly(newest, middle)
    }

    @Test
    fun `findProductTokensByBrandTokensAndTaxonomyForRetailer returns matching taxonomy products by newScore`() {
        val brandToken = brandDbSeeder.seed()
        val inactiveBrandToken = brandDbSeeder.seed(active = false)
        val taxonomyTypeToken = taxonomyTypeDbSeeder.seed().token
        val otherTaxonomyTypeToken = taxonomyTypeDbSeeder.seed(OTHER_TAXONOMY_TYPE).token
        seedProduct(brandToken, taxonomyTypeToken = taxonomyTypeToken, score = 30L)
        val lowestScore = seedProduct(brandToken, taxonomyTypeToken = taxonomyTypeToken, score = 10L)
        val middleScore = seedProduct(brandToken, taxonomyTypeToken = taxonomyTypeToken, score = 20L)
        seedProduct(brandToken, taxonomyTypeToken = otherTaxonomyTypeToken, score = 0L)
        seedProduct(brandToken, score = 0L)
        seedProduct(inactiveBrandToken, taxonomyTypeToken = taxonomyTypeToken, score = 0L)

        val result = transactor.callReplicaReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokensAndTaxonomyForRetailer(
                session = session,
                brandTokens = listOf(brandToken, inactiveBrandToken),
                taxonomyTypeTokens = listOf(taxonomyTypeToken),
                forSaleOnly = true,
                maxResults = 2,
            )
        }

        assertThat(result).containsExactly(lowestScore, middleScore)
    }

    private fun seedProduct(
        brandToken: Token<BRAND>,
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        saleState: Product.State = Product.State.FOR_SALE,
        score: Long = 0L,
        firstPurchasableAt: DateTime? = null,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        isPreorderable: Boolean = false,
    ): Token<PRODUCT> {
        return serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = lifecycleState,
            saleState = saleState,
            score = score,
            firstPurchasableAt = firstPurchasableAt,
            taxonomyTypeToken = taxonomyTypeToken,
            isPreorderable = isPreorderable,
        ).token
    }

    private fun seedSeasonalPreorderProduct(
        brandToken: Token<BRAND>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): Token<PRODUCT> {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            taxonomyTypeToken = taxonomyTypeToken,
            isPreorderable = true,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            name = "Seasonal Option",
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
            expectedShipDate = SEASON_SHIP_DATE,
            expectedShipWindowDays = 0,
        )
        return productToken
    }
}
