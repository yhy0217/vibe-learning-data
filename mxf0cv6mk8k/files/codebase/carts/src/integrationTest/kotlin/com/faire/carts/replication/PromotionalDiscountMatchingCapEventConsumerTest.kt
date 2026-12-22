package com.faire.carts.replication

import com.faire.address.GeoConstraints.EUROPE_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbPromotionalDiscountMatchingCapTable
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.promotional_events.getFeaturedPromotionalEventType
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.common.PromotionalEventType.FAIRE_WINTER_MARKET_2022
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.proto.settings.PromotionalDiscountMatchingCap.ConfigurationType.FREE_SHIPPING_MATCH
import com.faire.proto.settings.PromotionalDiscountMatchingCap.ConfigurationType.PERCENTAGE_MATCH
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PromotionalDiscountMatchingCapEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var promotionalDiscountMatchingCapsProviderDataLoader: PromotionalDiscountMatchingCapsProvider.DataLoader
    private lateinit var featuredPromotionalEventType: PromotionalEventType

    @BeforeEach
    fun setup() {
        featuredPromotionalEventType = PromotionalEventType.getFeaturedPromotionalEventType()
    }

    @Test
    fun `upserting promotional event discount caps`() {
        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = featuredPromotionalEventType,
            promotionalEventKey = featuredPromotionalEventType.name,
            configurationType = FREE_SHIPPING_MATCH,
        )

        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = featuredPromotionalEventType,
            promotionalEventKey = featuredPromotionalEventType.name,
            configurationType = PERCENTAGE_MATCH,
            discountMatchCapBps = 10_00L,
        )

        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = FAIRE_WINTER_MARKET_2022,
            promotionalEventKey = FAIRE_WINTER_MARKET_2022.name,
            configurationType = PERCENTAGE_MATCH,
            discountMatchCapBps = 5_00L,
        )

        val fwmEuropeCapEvent = testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = FAIRE_WINTER_MARKET_2022,
            promotionalEventKey = FAIRE_WINTER_MARKET_2022.name,
            configurationType = PERCENTAGE_MATCH,
            brandAudienceCriteria = AudienceCriteria(listOf(EUROPE_GEOCONSTRAINT)),
            retailerAudienceCriteria = AudienceCriteria(listOf(EUROPE_GEOCONSTRAINT)),
            discountMatchCapBps = 5_00L,
        )

        transactor.callReplicaReadOnly { session ->
            val fsmFreeShippingCap = session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                addEq(caps.promotionalEventType, featuredPromotionalEventType)
                addEq(caps.configurationType, FREE_SHIPPING_MATCH)
            }.uniqueResult()!!
            with(fsmFreeShippingCap) {
                assertThat(brandAudienceCriteria).isNull()
                assertThat(retailerAudienceCriteria).isNull()
                assertThat(discountMatchCapBps).isEqualTo(0L)
            }

            val fsmPercentCap = session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                addEq(caps.promotionalEventType, featuredPromotionalEventType)
                addEq(caps.configurationType, PERCENTAGE_MATCH)
            }.uniqueResult()!!
            with(fsmPercentCap) {
                assertThat(brandAudienceCriteria).isNull()
                assertThat(retailerAudienceCriteria).isNull()
                assertThat(discountMatchCapBps).isEqualTo(10_00L)
            }

            val fwmPercentCap = session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                addEq(caps.promotionalEventType, FAIRE_WINTER_MARKET_2022)
                addEq(caps.configurationType, PERCENTAGE_MATCH)
                addIsNull(caps.brandAudienceCriteria)
            }.uniqueResult()!!
            with(fwmPercentCap) {
                assertThat(retailerAudienceCriteria).isNull()
                assertThat(discountMatchCapBps).isEqualTo(5_00L)
            }

            val fwmEuropePercentCap = session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                addEq(caps.promotionalEventType, FAIRE_WINTER_MARKET_2022)
                addEq(caps.configurationType, PERCENTAGE_MATCH)
                addIsNotNull(caps.brandAudienceCriteria)
            }.uniqueResult()!!
            with(fwmEuropePercentCap) {
                assertThat(brandAudienceCriteria!!.geoConstraints.single()).isEqualTo(EUROPE_GEOCONSTRAINT)
                assertThat(retailerAudienceCriteria!!.geoConstraints.single()).isEqualTo(EUROPE_GEOCONSTRAINT)
                assertThat(discountMatchCapBps).isEqualTo(5_00L)
            }
        }

        eventBus.simulatePublish(
            fwmEuropeCapEvent.copy(version = fwmEuropeCapEvent.version + 1, discountMatchCapBps = 8_00L),
        )

        transactor.callReplicaReadOnly { session ->
            val fwmEuropePercentCap = session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                addEq(caps.promotionalEventType, FAIRE_WINTER_MARKET_2022)
                addEq(caps.configurationType, PERCENTAGE_MATCH)
                addIsNotNull(caps.brandAudienceCriteria)
            }.uniqueResult()!!
            with(fwmEuropePercentCap) {
                assertThat(brandAudienceCriteria!!.geoConstraints.single()).isEqualTo(EUROPE_GEOCONSTRAINT)
                assertThat(retailerAudienceCriteria!!.geoConstraints.single()).isEqualTo(EUROPE_GEOCONSTRAINT)
                assertThat(discountMatchCapBps).isEqualTo(8_00L)
            }
        }
    }

    @Test
    fun `get promotional discount matching caps by promotional event type`() {
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime().plusDays(12),
            endAt = clock.currentDateTime().plusDays(17),
        )

        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = featuredPromotionalEventType,
            promotionalEventKey = featuredPromotionalEventType.name,
            configurationType = PERCENTAGE_MATCH,
            discountMatchCapBps = 5_00L,
        )

        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = featuredPromotionalEventType,
            promotionalEventKey = featuredPromotionalEventType.name,
            configurationType = FREE_SHIPPING_MATCH,
            discountMatchCapBps = 0L,
        )

        assertThat(
            promotionalDiscountMatchingCapsProviderDataLoader
                .loadPromotionalDiscountMatchingCapsByPromotionalEventType(featuredPromotionalEventType),
        ).containsExactlyInAnyOrder(
            PromotionalDiscountMatchingCap(
                promotionalEventType = featuredPromotionalEventType,
                promotionalEventKey = featuredPromotionalEventType.name,
                configurationType = PERCENTAGE_MATCH,
                discountMatchCapBps = 5_00L,
            ),
            PromotionalDiscountMatchingCap(
                promotionalEventType = featuredPromotionalEventType,
                promotionalEventKey = featuredPromotionalEventType.name,
                configurationType = FREE_SHIPPING_MATCH,
                discountMatchCapBps = 0L,
            ),
        )
    }

    @Test
    fun `get promotional discount matching caps for an event that has already ended`() {
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime().minusDays(7),
            endAt = clock.currentDateTime().minusDays(1),
        )

        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = featuredPromotionalEventType,
            promotionalEventKey = featuredPromotionalEventType.name,
            configurationType = PERCENTAGE_MATCH,
            discountMatchCapBps = 5_00L,
        )

        assertThat(
            promotionalDiscountMatchingCapsProviderDataLoader
                .loadPromotionalDiscountMatchingCapsByPromotionalEventType(featuredPromotionalEventType),
        ).containsExactly(
            PromotionalDiscountMatchingCap(
                promotionalEventType = featuredPromotionalEventType,
                promotionalEventKey = featuredPromotionalEventType.name,
                configurationType = PERCENTAGE_MATCH,
                discountMatchCapBps = 5_00L,
            ),
        )
    }

    @Test
    fun `get no promotional discount matching caps when the promotional event is not configured`() {
        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = featuredPromotionalEventType,
            promotionalEventKey = featuredPromotionalEventType.name,
            configurationType = PERCENTAGE_MATCH,
            discountMatchCapBps = 5_00L,
        )

        assertThat(
            promotionalDiscountMatchingCapsProviderDataLoader
                .loadPromotionalDiscountMatchingCapsByPromotionalEventType(featuredPromotionalEventType),
        ).isEmpty()
    }
}
