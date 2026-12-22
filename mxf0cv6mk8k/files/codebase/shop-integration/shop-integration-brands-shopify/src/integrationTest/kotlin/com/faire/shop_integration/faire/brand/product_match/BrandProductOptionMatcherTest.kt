package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class BrandProductOptionMatcherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandProductOptionMatcher: BrandProductOptionMatcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `when a pos product option is matched by the automatic sku matcher, content sync jobs are triggered`() {
        brandsPosTester.enableAllContentSyncFields()

        brandsPosTester.runShopifyProductPullTasks()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )

        shopifyClient.updateProduct(
            product = testProducts.shopifyProducts.single().copy(
                title = "Updated Shopify Product Title",
                bodyHtml = "Updated Shopify Product Description",
                images = listOf(
                    testProducts.shopifyProducts.single().images.single().copy(
                        src = "https://example.com/updated-image-url.jpg",
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks() // This triggers automatic sku matching
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = testProducts.faireProducts.single()
        transactor.callReplicaReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireProduct.options.single().token!!.toToken(),
            )
            assertThat(dbBrandProductOptionMatch.match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)
        }

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        with(updatedFaireProduct) {
            assertThat(name).isEqualTo("Updated Shopify Product Title")
            assertThat(description).isEqualTo("Updated Shopify Product Description")
            assertThat(images).hasSize(1)
            assertThat(images.single().url).isEqualTo("https://example.com/updated-image-url.jpg")
        }
    }

    @Test
    fun `createOrUpdateMatches does not bump track_inventory_updated_at when replaying an unchanged match`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!.toToken<PRODUCT_OPTION>()

        val (dbBrandLinkId, dbPosOptionId, initialTrackInventoryUpdatedAt) = transactor.callPrimary { session ->
            val dbMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireOptionToken,
            )
            val dbPosOption = dbMatch.pos_product_option!!
            dbPosOption.setTrackInventory(clock, false)
            session.update(dbPosOption)
            UnchangedMatchFixture(
                brandLinkId = dbMatch.brand_link.id,
                posOptionId = dbPosOption.id,
                trackInventoryUpdatedAt = dbPosOption.track_inventory_updated_at,
            )
        }

        clock.advance(1, TimeUnit.DAYS)

        transactor.callPrimary { session ->
            val dbFaireOption = FaireBrandProductOptionQueries.findAllByTokens(session, listOf(faireOptionToken)).single()
            brandProductOptionMatcher.createOrUpdateMatches(
                session = session,
                dbBrandLink = session.load(dbBrandLinkId),
                dbOptionPairs = listOf(dbFaireOption to session.load(dbPosOptionId)),
                matchSourceData = MatchSourceData.Simple(BrandMatchSource.AUTOMATIC_BY_SKU),
            )
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(session.load(dbPosOptionId).track_inventory_updated_at).isEqualTo(initialTrackInventoryUpdatedAt)
        }
    }

    private data class UnchangedMatchFixture(
        val brandLinkId: Id<DbBrandLink>,
        val posOptionId: Id<DbPosProductOption>,
        val trackInventoryUpdatedAt: DateTime?,
    )
}
