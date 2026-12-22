package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.products.deleteProduct
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.DELETED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.UNMATCHED
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class FaireBrandProductPullerListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `match is updated for deleted products`() {
        val products = List(5) { brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken) }
        brandsPosTester.runFaireBrandPullTasks()

        val brandLinkId = brandsPosTester.getBrandLinkId()
        transactor.callPrimaryReadOnly { session ->
            for (product in products) {
                val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                    session,
                    brandLinkId = brandLinkId,
                    faireOptionToken = product.options.single().token!!.toToken(),
                )
                assertThat(dbBrandProductOptionMatch.match_status).isEqualTo(UNMATCHED)
            }
        }

        clock.advance(30, TimeUnit.MINUTES)

        val deletedProducts = products.take(2)
        for (product in deletedProducts) {
            serviceEventFixture.deleteProduct(
                brandToken = brandsPosTester.brandToken,
                productToken = product.token!!.toToken(),
            )
        }
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            for (product in deletedProducts) {
                val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                    session,
                    brandLinkId = brandLinkId,
                    faireOptionToken = product.options.single().token!!.toToken(),
                )
                assertThat(dbBrandProductOptionMatch.match_status).isEqualTo(DELETED)
            }
        }
    }

    @Test
    fun `matches will be created for all brand links`() {
        val products = List(3) { brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken) }
        brandsPosTester.runFaireBrandPullTasks()
        val brandLinkId = brandsPosTester.getBrandLinkId()

        transactor.callPrimaryReadOnly { session ->
            // Check that products are represented in option matches
            val optionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            val productsFromMatches = optionMatches.mapToSet { it.faire_product_option.productToken.id }
            assertThat(productsFromMatches)
                .hasSameElementsAs(products.map { it.token })

            assertThat(optionMatches.map { it.faire_product_option.token.id })
                .hasSameElementsAs(products.map { it.options.single().token })
        }

        clock.advance(1, TimeUnit.DAYS)

        // change to a different brand link
        brandsPosTester.unlinkShopifySalesChannel()
        val anotherShopifyStore = "another-shopify-store"
        shopifyAppLinker.installSalesChannelApp(anotherShopifyStore)
        val newPosLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = anotherShopifyStore,
        )

        // matches are created for the new brand link
        transactor.callPrimaryReadOnly { session ->
            val newBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, newPosLinkToken)!!
            val dbBrandProductOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, newBrandLink.id)
            assertThat(dbBrandProductOptionMatches.map { it.faire_product_option.token.id })
                .hasSameElementsAs(products.map { it.options.single().token })
        }
    }
}
