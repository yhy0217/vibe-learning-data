package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RESURFACE_WINDOW: Duration = Duration.standardDays(14)

/**
 * Covers [ShopifyMissingDraftsDismissService] directly against a draft candidate seeded via
 * [AutomaticProductOptionMatchingTestHelper]. Whether a dismissal excludes a product from the
 * missing-drafts search, or how a resurfaced dismissal reappears there, is already covered by
 * [ShopifyMissingDraftsServiceTest]; this suite only verifies the dismiss/delete decision and its
 * persisted state. The HTTP-ingress wiring and the brand-link-state guard stay covered by
 * DismissShopifyMissingDraftActionTest.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsDismissServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var dismissService: ShopifyMissingDraftsDismissService

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `keep inserts a dismissal row`() {
        val productToken = createMatchedDraftProduct()

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.KEEP)
    }

    @Test
    fun `delete calls the catalogs delete RPC and inserts a dismissal row`() {
        val productToken = createMatchedDraftProduct()

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.DELETE)
        assertThat(softDeletedProductTokens()).contains(productToken.id)
    }

    @Test
    fun `duplicate dismiss for the same product is idempotent`() {
        val productToken = createMatchedDraftProduct()

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)
        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.KEEP)
    }

    @Test
    fun `repeat keep dismiss restarts the resurface window`() {
        val productToken = createMatchedDraftProduct()
        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)
        val firstDismissedAt = storedLastDismissedAt(productToken)

        clock.advance(Duration.standardDays(3))
        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)

        assertThat(firstDismissedAt).isEqualTo(clock.currentDateTime().minusDays(3))
        assertThat(storedLastDismissedAt(productToken)).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `delete overwrites a resurfaced keep dismissal with a permanent delete`() {
        val productToken = createMatchedDraftProduct()
        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)
        clock.advance(RESURFACE_WINDOW)

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.DELETE)
        assertThat(softDeletedProductTokens()).contains(productToken.id)
    }

    @Test
    fun `repeat delete dismiss leaves the permanent dismissal untouched`() {
        val productToken = createMatchedDraftProduct()
        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)
        val firstDismissedAt = storedLastDismissedAt(productToken)

        clock.advance(Duration.standardDays(1))
        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.DELETE)
        assertThat(storedLastDismissedAt(productToken)).isEqualTo(firstDismissedAt)
    }

    @Test
    fun `allows dismiss when only the option-level lifecycle is draft`() {
        val productToken = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.DRAFT,
        )

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.KEEP)
    }

    @Test
    fun `allows dismiss when only the product-level lifecycle is draft`() {
        val productToken = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.DRAFT,
            optionLifecycleState = Product.LifecycleState.PUBLISHED,
        )

        dismiss(productToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP)

        assertThat(storedActionType(productToken)).isEqualTo(BestsellerNudgeDismissalActionType.KEEP)
    }

    @Test
    fun `rejects dismiss for a product that is not a missing-draft candidate`() {
        val publishedProductToken = optionMatchingTestHelper
            .seedMatchedProductPair(brandsPosTester)
            .faireProduct
            .token!!
            .toToken<PRODUCT>()

        assertThatThrownBy {
            dismiss(publishedProductToken, SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)
        }.isBadRequest()

        assertThat(storedActionType(publishedProductToken)).isNull()
    }

    @Test
    fun `rejects dismiss of a draft candidate owned by a different brand link`() {
        val victimProductToken = createMatchedDraftProduct()
        val attackerTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("attacker-brand-shop")
            .buildBrandTester()

        assertThatThrownBy {
            dismiss(
                productToken = victimProductToken,
                actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE,
                brandToken = attackerTester.brandToken,
                brandLinkId = attackerTester.getBrandLinkId(),
            )
        }.isBadRequest()

        assertThat(storedActionType(victimProductToken, attackerTester.brandToken)).isNull()
        assertThat(storedActionType(victimProductToken, brandsPosTester.brandToken)).isNull()
        assertThat(softDeletedProductTokens()).doesNotContain(victimProductToken.id)
    }

    private fun createMatchedDraftProduct(
        productLifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
        optionLifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
    ): Token<PRODUCT> {
        val pair = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val faireProductToken = pair.faireProduct.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbProduct = FaireBrandProductQueries.findByToken(session, faireProductToken.id)
                dbProduct.lifecycle_state2 = productLifecycleState
                dbProduct.options.forEach {
                    it.lifecycle_state2 = optionLifecycleState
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
        brandToken: Token<BRAND> = brandsPosTester.brandToken,
        brandLinkId: Id<DbBrandLink> = brandsPosTester.getBrandLinkId(),
    ) {
        dismissService.dismiss(
            brandToken = brandToken,
            brandLinkId = brandLinkId,
            faireProductToken = productToken,
            actionType = actionType,
        )
    }

    private fun storedActionType(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND> = brandsPosTester.brandToken,
    ): String? {
        return transactor.callPrimaryReadOnly { session ->
            BestsellerNudgeMissingDraftDismissalQueries
                .singleOrNullByBrandAndProductToken(session, brandToken, productToken)
                ?.actionType
        }
    }

    private fun storedLastDismissedAt(productToken: Token<PRODUCT>): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            BestsellerNudgeMissingDraftDismissalQueries
                .singleOrNullByBrandAndProductToken(session, brandsPosTester.brandToken, productToken)
                ?.lastDismissedAt
        }
    }

    private fun softDeletedProductTokens(): List<String?> {
        return brandFaireInternalClient
            .getAllProductsInState(Product.LifecycleState.SOFT_DELETED, brandsPosTester.brandToken)
            .map { it.token }
    }
}
