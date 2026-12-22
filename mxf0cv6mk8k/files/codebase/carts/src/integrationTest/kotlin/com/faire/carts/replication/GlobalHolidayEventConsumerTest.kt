package com.faire.carts.replication

import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.DbGlobalHolidayTable
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.time.timeAtStartOfDay
import com.faire.core.time.today
import com.faire.events.GlobalHolidayEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ORDERS)
internal class GlobalHolidayEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `event is replicated`() {
        eventBus.simulatePublish(
            GlobalHolidayEvent(
                version = 0,
                country = Country.CAN,
                date = clock.timeAtStartOfDay(),
                holidayName = "Being Alive",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbHoliday = session.createYawnCriteria(DbGlobalHolidayTable) { globalHoliday ->
                addEq(globalHoliday.country, Country.CAN)
            }
                .uniqueResult()!!
            with(dbHoliday) {
                assertThat(this.holidayName).isEqualTo("Being Alive")
                assertThat(this.country).isEqualTo(Country.CAN)
                assertThat(this.dateOfHoliday).isEqualTo(clock.today().toDateTimeAtStartOfDay())
            }
        }
    }
}
