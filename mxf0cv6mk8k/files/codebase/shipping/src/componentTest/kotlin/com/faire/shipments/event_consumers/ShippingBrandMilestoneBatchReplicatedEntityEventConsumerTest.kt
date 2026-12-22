package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingBrandMilestone
import com.faire.shipping.persistence.entities.DbShippingBrandMilestoneTable
import com.faire.test.FaireTestRule
import com.faire.users.BrandMilestoneEvent
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private val SEEN_BANNER = BrandMilestone.BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER
private val DISMISSED_BANNER = BrandMilestone.BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER
private val UNREPLICATED_MILESTONE =
    BrandMilestone.HAS_ACCEPTED_GUARANTEED_SHIPPING_TERMS_AND_CONDITIONS

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandMilestoneBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer: ShippingBrandMilestoneBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new milestone to the shipping CRDB table`() {
        val brandToken = Token.generate<BRAND>()
        val createdAt = DateTime.parse("2026-01-02T03:04:05Z")

        consumer.consumeBatch(
            listOf(milestoneEvent(brandToken = brandToken, version = 1, count = 2, createdAt = createdAt)),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, brandToken, SEEN_BANNER) }
        assertThat(saved.brandToken).isEqualTo(brandToken)
        assertThat(saved.brandMilestone).isEqualTo(SEEN_BANNER)
        assertThat(saved.count).isEqualTo(2L)
        assertThat(saved.sourceVersion).isEqualTo(1L)
        assertThat(saved.createdAt).isEqualTo(createdAt)
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(milestoneEvent(brandToken = brandToken, version = 1, count = 1)))

        consumer.consumeBatch(listOf(milestoneEvent(brandToken = brandToken, version = 2, count = 3)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, brandToken, SEEN_BANNER) }
        assertThat(saved.count).isEqualTo(3L)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(milestoneEvent(brandToken = brandToken, version = 2, count = 3)))

        consumer.consumeBatch(listOf(milestoneEvent(brandToken = brandToken, version = 1, count = 1)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, brandToken, SEEN_BANNER) }
        assertThat(saved.count).isEqualTo(3L)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    @Test
    fun `consumeBatch keeps one row per milestone for the same brand`() {
        val brandToken = Token.generate<BRAND>()

        consumer.consumeBatch(
            listOf(
                milestoneEvent(brandToken = brandToken, version = 1, count = 1, milestone = SEEN_BANNER),
                milestoneEvent(brandToken = brandToken, version = 1, count = 5, milestone = DISMISSED_BANNER),
            ),
        )

        val saved = transactor.callPrimaryReadOnly { session ->
            listOf(
                fetch(session, brandToken, SEEN_BANNER),
                fetch(session, brandToken, DISMISSED_BANNER),
            )
        }
        assertThat(saved.map { it.count }).containsExactly(1L, 5L)
    }

    @Test
    fun `consumeBatch drops a milestone shipping does not replicate`() {
        val brandToken = Token.generate<BRAND>()
        assertThat(ShippingReplicatedBrandMilestones.MILESTONES).doesNotContain(UNREPLICATED_MILESTONE)

        consumer.consumeBatch(
            listOf(milestoneEvent(brandToken = brandToken, version = 1, count = 1, milestone = UNREPLICATED_MILESTONE)),
        )

        val saved = transactor.callPrimaryReadOnly { fetchOrNull(it, brandToken, UNREPLICATED_MILESTONE) }
        assertThat(saved).isNull()
    }

    private fun fetch(
        session: ReadSession,
        brandToken: Token<BRAND>,
        milestone: BrandMilestone,
    ): DbShippingBrandMilestone = fetchOrNull(session, brandToken, milestone)!!

    private fun fetchOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        milestone: BrandMilestone,
    ): DbShippingBrandMilestone? {
        return session.createYawnCriteria(DbShippingBrandMilestoneTable) {
            addEq(it.brandToken, brandToken)
            addEq(it.brandMilestone, milestone)
        }.uniqueResult()
    }

    private fun milestoneEvent(
        brandToken: Token<BRAND>,
        version: Long,
        count: Long,
        milestone: BrandMilestone = SEEN_BANNER,
        createdAt: DateTime? = null,
    ): BrandMilestoneEvent {
        return BrandMilestoneEvent(
            version = version,
            brandToken = brandToken,
            brandMilestone = milestone,
            count = count,
            createdAt = createdAt,
        )
    }
}
