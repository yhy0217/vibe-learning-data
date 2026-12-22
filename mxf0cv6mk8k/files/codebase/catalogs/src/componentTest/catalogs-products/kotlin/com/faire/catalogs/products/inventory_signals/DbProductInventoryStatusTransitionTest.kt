package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransitionTable
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.persistence.queries.ProductInventoryStatusTransitionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_INVENTORY_STATUS_TRANSITION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private object DbProductInventoryStatusTransitionTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class DbProductInventoryStatusTransitionTest {

    @MiskTestModule
    private val module = DbProductInventoryStatusTransitionTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `new transition is stored pending and expires after thirty days`() {
        val now = clock.currentDateTime()

        val token = save()

        assertThat(load(token)).isEqualTo(
            TransitionRow(
                brandToken = brandToken,
                productToken = productToken,
                fromStatus = ProductInventoryStatus.IN_STOCK,
                toStatus = ProductInventoryStatus.OUT_OF_STOCK,
                notifiedAt = null,
                digestToken = null,
                reason = null,
                expiresAtMillis = now.plusDays(30).millis,
            ),
        )
    }

    @Test
    fun `marking a transition notified stores the digest and reason`() {
        val token = save()
        val notifiedAt = clock.currentDateTime().plusMinutes(15)

        transactor.callPrimary { session ->
            val transition = session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
                addEq(transitions.token, token)
            }.uniqueResult()!!
            transition.markNotified(
                notifiedAt = notifiedAt,
                digestToken = "digest",
                reason = ProductInventoryStatusTransitionReason.SENT,
            )
            session.update(transition)
        }

        val row = load(token)
        assertThat(row.notifiedAt?.millis).isEqualTo(notifiedAt.millis)
        assertThat(row.digestToken).isEqualTo("digest")
        assertThat(row.reason).isEqualTo(ProductInventoryStatusTransitionReason.SENT)
    }

    @Test
    fun `existsNotifiedByBrandTokenBefore matches only matching reasons notified strictly before cutoff`() {
        val token = save()
        val notifiedAt = clock.currentDateTime().plusMinutes(15)
        transactor.callPrimary { session ->
            val transition = session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
                addEq(transitions.token, token)
            }.uniqueResult()!!
            transition.markNotified(notifiedAt, "digest", ProductInventoryStatusTransitionReason.SENT)
            session.update(transition)
        }

        fun exists(
            reasons: List<ProductInventoryStatusTransitionReason>,
            cutoff: DateTime,
            targetBrandToken: Token<BRAND> = brandToken,
        ): Boolean = transactor.callPrimaryReadOnly { session ->
            ProductInventoryStatusTransitionQueries.existsNotifiedByBrandTokenBefore(
                session = session,
                brandToken = targetBrandToken,
                reasons = reasons,
                notifiedBefore = cutoff,
            )
        }

        val sent = listOf(ProductInventoryStatusTransitionReason.SENT)
        val control = listOf(ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL)
        assertThat(exists(sent, notifiedAt.plusSeconds(1))).isTrue()
        assertThat(exists(sent, notifiedAt)).isFalse()
        assertThat(exists(control, notifiedAt.plusSeconds(1))).isFalse()
        assertThat(exists(listOf(), notifiedAt.plusSeconds(1))).isFalse()
        assertThat(exists(sent, notifiedAt.plusSeconds(1), Token.generate())).isFalse()
    }

    private fun save(): Token<PRODUCT_INVENTORY_STATUS_TRANSITION> = transactor.callPrimary { session ->
        val transition = DbProductInventoryStatusTransition(
            brandToken = brandToken,
            productToken = productToken,
            fromStatus = ProductInventoryStatus.IN_STOCK,
            toStatus = ProductInventoryStatus.OUT_OF_STOCK,
            now = clock.currentDateTime(),
        )
        session.save(transition)
        transition.token
    }

    private fun load(token: Token<PRODUCT_INVENTORY_STATUS_TRANSITION>): TransitionRow =
        transactor.callPrimaryReadOnly { session ->
            val transition = session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
                addEq(transitions.token, token)
            }.uniqueResult()!!
            TransitionRow(
                brandToken = transition.brandToken,
                productToken = transition.productToken,
                fromStatus = transition.fromStatus,
                toStatus = transition.toStatus,
                notifiedAt = transition.notifiedAt,
                digestToken = transition.digestToken,
                reason = transition.reason,
                expiresAtMillis = transition.expiresAt.millis,
            )
        }

    private data class TransitionRow(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val fromStatus: ProductInventoryStatus,
        val toStatus: ProductInventoryStatus,
        val notifiedAt: DateTime?,
        val digestToken: String?,
        val reason: ProductInventoryStatusTransitionReason?,
        val expiresAtMillis: Long,
    )
}
