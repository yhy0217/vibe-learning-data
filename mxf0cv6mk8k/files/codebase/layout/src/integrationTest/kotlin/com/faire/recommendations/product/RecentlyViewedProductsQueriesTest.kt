package com.faire.recommendations.product

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.recommendations.recentlyViewedProductTokens
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.restricted_products.AlcoholSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class RecentlyViewedProductsQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: Token<TokenType.BRAND>
    private lateinit var alcoholRestrictedRetailer: RetailerUserTester
    private lateinit var beerProduct: Token<TokenType.PRODUCT>
    private lateinit var restrictedTaxonomyType: Token<TokenType.TAXONOMY_TYPE>

    @BeforeEach
    fun setUp() {
        val brandEvent = testSetupHelper.createBrand()
        brand = brandEvent.token

        setupAlcoholRestrictedEnvironment()
    }

    @Test
    fun `recentlyViewedProductTokens for non alcohol product pages for alcohol restricted user`() {
        val product1Token = createNonAlcoholProduct()
        val product2Token = createNonAlcoholProduct()
        val product3Token = createNonAlcoholProduct()

        createRetailerProductVisits(
            retailerToken = alcoholRestrictedRetailer.token,
            productTokens = listOf(product1Token, product2Token, product3Token),
        )
        transactor.callPrimaryReadOnly { session ->
            val recentlyViewedProducts = session.recentlyViewedProductTokens(
                retailerToken = alcoholRestrictedRetailer.token,
                lookBackStartAt = clock.currentDateTime().minusDays(30),
                maxResults = 20,
            )

            // The visits are returned most recent to oldest so we reverse the list of tokens
            assertThat(recentlyViewedProducts.map { it.productToken })
                .containsExactly(product3Token, product2Token, product1Token)
        }

        transactor.callPrimaryReadOnly { session ->
            // Verify that excluded tokens works correctly
            val recentlyViewedProductsWithExclusions = session.recentlyViewedProductTokens(
                retailerToken = alcoholRestrictedRetailer.token,
                lookBackStartAt = clock.currentDateTime().minusDays(30),
                excludedProductTokens = setOf(product2Token),
                maxResults = 20,
            )

            assertThat(recentlyViewedProductsWithExclusions.map { it.productToken })
                .containsExactly(product3Token, product1Token)
        }
    }

    @Test
    fun `recentlyViewedProductTokens filters out alcohol taxonomy types for alcohol restricted retailer`() {
        val product1Token = createNonAlcoholProduct()
        val product2Token = createNonAlcoholProduct()

        createRetailerProductVisits(
            retailerToken = alcoholRestrictedRetailer.token,
            productTokens = listOf(product1Token, product2Token, beerProduct),
        )

        transactor.callPrimaryReadOnly { session ->
            // Test with excluded taxonomy types (should filter out beer)
            val recentlyViewedProducts = session.recentlyViewedProductTokens(
                retailerToken = alcoholRestrictedRetailer.token,
                excludedTaxonomyTypeTokens = setOf(restrictedTaxonomyType.id.toToken()),
                maxResults = 20,
                lookBackStartAt = clock.currentDateTime().minusDays(30),
            )

            assertThat(recentlyViewedProducts.map { it.productToken })
                .containsExactly(product2Token, product1Token)
        }

        transactor.callPrimaryReadOnly { session ->
            // When we don't pass excludedTaxonomyTypeTokens then all products get returned
            val allRecentlyViewedProducts = session.recentlyViewedProductTokens(
                retailerToken = alcoholRestrictedRetailer.token,
                lookBackStartAt = clock.currentDateTime().minusDays(30),
                maxResults = 20,
            )

            assertThat(allRecentlyViewedProducts.map { it.productToken })
                .containsExactly(beerProduct.id.toToken(), product2Token, product1Token)
        }

        transactor.callPrimaryReadOnly { session ->
            // We can still excluded by token
            val excludedByToken = session.recentlyViewedProductTokens(
                retailerToken = alcoholRestrictedRetailer.token,
                lookBackStartAt = clock.currentDateTime().minusDays(30),
                excludedProductTokens = setOf(product1Token),
                maxResults = 20,
            )

            assertThat(excludedByToken.map { it.productToken })
                .containsExactly(beerProduct.id.toToken(), product2Token)
        }
    }

    private fun setupAlcoholRestrictedEnvironment() {
        // Create alcohol-restricted retailer
        alcoholRestrictedRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
        )

        // Set up alcohol settings
        val taxonomyTypeEvent = testSetupHelper.createTaxonomyType(name = "Elixir")
        restrictedTaxonomyType = taxonomyTypeEvent.token

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.NLD),
        )

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(restrictedTaxonomyType),
        )

        // Create beer product with restricted taxonomy
        val alcoholBrand = testSetupHelper.createBrand()
        beerProduct = testSetupHelper.createProductForBrand(
            brandToken = alcoholBrand.token,
            taxonomyType = taxonomyTypeEvent.name,
            name = "Beer",
            images = listOf(Image(url = "https://cdn.faire.com/beer.jpg", type = Image.Type.HERO)),
        ).token
    }

    private fun createNonAlcoholProduct(): Token<TokenType.PRODUCT> {
        return testSetupHelper.createProductForBrand(brand).token
    }

    private fun createRetailerProductVisits(
        retailerToken: Token<TokenType.RETAILER>,
        productTokens: List<Token<TokenType.PRODUCT>>,
    ) {
        // Create retailer product visits in chronological order
        for (index in productTokens.indices) {
            val productToken = productTokens[index]
            testSetupHelper.createRetailerProductVisitData(
                retailerToken = retailerToken,
                productToken = productToken,
                lastPerformedAt = clock.currentDateTime().plusHours(index),
            )
        }
    }
}
