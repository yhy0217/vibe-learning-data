package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest.Decision
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest.DecisionType
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PENDING_SCORE = 0.6

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UpdateEntityResolutionPendingLinksActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var action: UpdateEntityResolutionPendingLinksAction

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `confirming a pending link links the Shopify variant to the proposed Faire option`() {
        val (faireOptionToken, shopifyVariantId) = seedPendingLink()

        updatePendingLinks(confirm(faireOptionToken))

        transactor.callPrimaryReadOnly { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faireProductOptionToken).isEqualTo(faireOptionToken)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyVariantId.toString())
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2)
            }
        }
    }

    @Test
    fun `rejects the request when the brand link is not linked`() {
        val (faireOptionToken, _) = seedPendingLink()
        brandsPosTester.unlinkShopifySalesChannel()
        jobPublisher.runJobs(false)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        assertThatThrownBy { updatePendingLinks(confirm(faireOptionToken)) }.isBadRequest("LINKING is not LINKED")
    }

    @Test
    fun `rejects the request when entity resolution matching is off for the brand`() {
        val (faireOptionToken, _) = seedPendingLink()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)

        assertThatThrownBy { updatePendingLinks(confirm(faireOptionToken)) }
            .isForbidden("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand")
    }

    private fun seedPendingLink(): Pair<Token<PRODUCT_OPTION>, Long> {
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(title = "Candle", variants = listOf(ShopifyProductVariant(title = "Fig", sku = "fig"))),
        )
        brandsPosTester.runShopifyProductPullTasks()
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val shopifyVariantId = shopifyProduct.variants.single().id!!
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                faireProductOptionToken = faireOptionToken,
                requestToken = Token.generate(),
                shopifyVariantId = shopifyVariantId,
                confidenceScore = PENDING_SCORE,
            )
        }
        return faireOptionToken to shopifyVariantId
    }

    private fun confirm(faireOptionToken: Token<PRODUCT_OPTION>): Decision {
        return Decision(faireProductOptionToken = faireOptionToken.id, decisionType = DecisionType.CONFIRM)
    }

    private fun updatePendingLinks(vararg decisions: Decision) {
        brandsPosTester.inBrandLinkScope {
            action.updatePendingLinks(UpdateEntityResolutionPendingLinksRequest(decisions = decisions.toList()))
        }
    }
}
