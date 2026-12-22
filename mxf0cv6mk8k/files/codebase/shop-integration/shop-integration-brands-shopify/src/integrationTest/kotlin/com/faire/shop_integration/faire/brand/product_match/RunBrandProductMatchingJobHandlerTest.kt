package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class RunBrandProductMatchingJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var runBrandProductMatchingJobHandler: RunBrandProductMatchingJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester =
            shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `creates matches for all unmatched options on the brand link`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandToken).options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode)),
            ),
        )

        // Pull both sides with auto-matching off so options are persisted without being matched
        brandsPosTester.toggleAutomaticSkuMatching(false)
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()
        enableAutomaticMatchingWithoutTriggeringSkuMatcher()

        val jobRun = runBrandProductMatchingJobHandler.handle(RunBrandProductMatchingJob(brandToken = brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(
                session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
                    .single { it.faire_product_option.token.id == faireProductOption.token },
            ) {
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SKU)
            }
        }
    }

    @Test
    fun `skips matching when there is no active brand link`() {
        val unknownBrandToken = Token.generate<BRAND>()

        val jobRun = runBrandProductMatchingJobHandler.handle(RunBrandProductMatchingJob(brandToken = unknownBrandToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
    }

    @Test
    fun `skips matching when automatic product matching is disabled on the brand link`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandToken).options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode)),
            ),
        )

        brandsPosTester.toggleAutomaticSkuMatching(false)
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()
        // automatic matching stays OFF on the brand link

        val jobRun = runBrandProductMatchingJobHandler.handle(RunBrandProductMatchingJob(brandToken = brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(
                session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
                    .single { it.faire_product_option.token.id == faireProductOption.token },
            ) {
                assertThat(match_status).isEqualTo(MatchStatus.UNMATCHED)
            }
        }
    }

    private fun enableAutomaticMatchingWithoutTriggeringSkuMatcher() {
        transactor.callPrimary { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!.enableAutomaticProductMatching()
        }
    }
}
