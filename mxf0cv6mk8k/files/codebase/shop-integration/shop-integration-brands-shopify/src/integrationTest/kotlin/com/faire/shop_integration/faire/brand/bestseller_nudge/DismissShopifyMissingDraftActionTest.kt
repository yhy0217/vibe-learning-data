package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.shop_integration.DismissShopifyMissingDraftRequest
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

/**
 * Covers only the ingress-level behavior of [DismissShopifyMissingDraftAction] that can't be
 * proven on [ShopifyMissingDraftsDismissService] directly: that the action correctly derives the
 * brand/brand-link from the Shopify link scope and delegates to the service, and that the
 * link-state guard rejects a request before the service ever runs. The dismiss/delete decision
 * logic itself (idempotence, resurface windows, draft-candidate eligibility, cross-brand-link
 * isolation) is covered by ShopifyMissingDraftsDismissServiceTest.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class DismissShopifyMissingDraftActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var dismissAction: DismissShopifyMissingDraftAction

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `dismiss delegates to the service and persists the dismissal`() {
        val productToken = createMatchedDraftProduct()

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.KEEP)
    }

    @Test
    fun `throws when brand link is not in a linked state`() {
        val productToken = createMatchedDraftProduct()
        brandsPosTester.unlinkShopifySalesChannel()
        // Don't run jobs so that we will remain in a LINKING state
        jobPublisher.runJobs(false)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        assertThatThrownBy {
            dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)
        }.isBadRequest("LINKING is not LINKED")
    }

    private fun createMatchedDraftProduct(): Token<PRODUCT> {
        val pair = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val faireProductToken = pair.faireProduct.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbProduct = FaireBrandProductQueries.findByToken(session, faireProductToken.id)
                dbProduct.lifecycle_state2 = DRAFT
                dbProduct.options.forEach {
                    it.lifecycle_state2 = DRAFT
                    session.save(it)
                }
                session.save(dbProduct)
            }
        }
        return faireProductToken
    }

    private fun dismiss(
        productToken: Token<PRODUCT>,
        actionType: ShopifyMissingDraftDismissActionType,
    ) {
        brandsPosTester.inBrandLinkScope {
            dismissAction.dismissMissingDraft(
                DismissShopifyMissingDraftRequest(
                    faireProductToken = productToken.id,
                    actionType = actionType,
                ),
            )
        }
    }

    private fun storedActionType(productToken: Token<PRODUCT>): String? {
        return transactor.callPrimaryReadOnly { session ->
            BestsellerNudgeMissingDraftDismissalQueries
                .singleOrNullByBrandAndProductToken(session, brandsPosTester.brandToken, productToken)
                ?.actionType
        }
    }
}
