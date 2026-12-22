package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP
import com.faire.shop_integration.faire.brand.bestseller_nudge.BestsellerNudgeDismissalActionType.DELETE
import com.faire.shop_integration.faire.brand.bestseller_nudge.BestsellerNudgeDismissalActionType.KEEP
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class BestsellerNudgeMissingDraftDismissalPersistenceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `persists and reads back a dismissal with all columns mapped`() {
        val brandToken = Token.generate<BRAND>()
        val faireProductToken = Token.generate<PRODUCT>()
        val dismissedAt = clock.currentDateTime()

        val id: Id<DbBestsellerNudgeMissingDraftDismissal> = transactor.callPrimary { session ->
            DbBestsellerNudgeMissingDraftDismissal.Factory.create(
                session = session,
                brandToken = brandToken,
                faireProductToken = faireProductToken,
                actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP,
                dismissedAt = dismissedAt,
            ).id
        }

        val fetched = transactor.callPrimaryReadOnly { session ->
            session.get(DbBestsellerNudgeMissingDraftDismissal::class, id)
        }!!

        with(fetched) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.faireProductToken).isEqualTo(faireProductToken)
            assertThat(actionType).isEqualTo(KEEP)
            assertThat(lastDismissedAt).isEqualTo(dismissedAt)
            assertThat(isCreatedAtInitialized()).isTrue()
            assertThat(isUpdatedAtInitialized()).isTrue()
        }
    }

    @Test
    fun `records a repeat dismissal by moving lastDismissedAt forward`() {
        val brandToken = Token.generate<BRAND>()
        val faireProductToken = Token.generate<PRODUCT>()

        val id: Id<DbBestsellerNudgeMissingDraftDismissal> = transactor.callPrimary { session ->
            DbBestsellerNudgeMissingDraftDismissal.Factory.create(
                session = session,
                brandToken = brandToken,
                faireProductToken = faireProductToken,
                actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP,
                dismissedAt = clock.currentDateTime(),
            ).id
        }

        clock.advance(Duration.ofDays(20))
        val redismissedAt = clock.currentDateTime()
        transactor.callPrimary { session ->
            val dismissal = session.get(DbBestsellerNudgeMissingDraftDismissal::class, id)!!
            dismissal.recordDismissal(
                actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE,
                dismissedAt = redismissedAt,
            )
            session.update(dismissal)
        }

        val fetched = transactor.callPrimaryReadOnly { session ->
            session.get(DbBestsellerNudgeMissingDraftDismissal::class, id)
        }!!

        with(fetched) {
            assertThat(actionType).isEqualTo(DELETE)
            assertThat(lastDismissedAt).isEqualTo(redismissedAt)
        }
    }
}
