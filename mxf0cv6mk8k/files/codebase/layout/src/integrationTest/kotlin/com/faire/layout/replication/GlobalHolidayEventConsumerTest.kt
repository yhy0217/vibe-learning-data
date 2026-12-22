package com.faire.layout.replication

import com.faire.address.Country
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.dates.BusinessDaysCalculator
import com.faire.events.GlobalHolidayEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.dates.LayoutBusinessDaysDataLoader
import com.faire.layout.persistence.DbGlobalHolidayTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val CANADA_DAY_2026 = DateTime(2026, 7, 1, 0, 0)
private val CANADA_DAY_2027 = DateTime(2027, 7, 1, 0, 0)
private val INDEPENDENCE_DAY_2026 = DateTime(2026, 7, 4, 0, 0)

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GlobalHolidayEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var businessDaysDataLoader: LayoutBusinessDaysDataLoader

    @Test
    fun `a published holiday is replicated keyed on its country and date`() {
        eventBus.simulatePublish(holiday(Country.CAN, CANADA_DAY_2026, "Canada Day"))

        transactor.callReplicaReadOnly { session ->
            val dbHoliday = session.createYawnCriteria(DbGlobalHolidayTable) { holidays ->
                addEq(holidays.cid.country, Country.CAN)
                addEq(holidays.cid.dateOfHoliday, CANADA_DAY_2026)
            }.uniqueResult()!!

            assertThat(dbHoliday.holidayName).isEqualTo("Canada Day")
        }
    }

    @Test
    fun `replicated holidays are served to the business days calculator by country and year`() {
        eventBus.simulatePublish(holiday(Country.CAN, CANADA_DAY_2026, "Canada Day"))
        eventBus.simulatePublish(holiday(Country.CAN, CANADA_DAY_2027, "Canada Day"))
        eventBus.simulatePublish(holiday(Country.USA, INDEPENDENCE_DAY_2026, "Independence Day"))

        val canada2026 = BusinessDaysCalculator.CacheKey(country = Country.CAN, year = 2026)

        assertThat(businessDaysDataLoader.loadHolidaysInYearForCountryForCache(setOf(canada2026)))
            .isEqualTo(mapOf(canada2026 to setOf(CANADA_DAY_2026)))
    }

    private fun holiday(country: Country, date: DateTime, name: String): GlobalHolidayEvent {
        return GlobalHolidayEvent(version = 0, country = country, date = date, holidayName = name)
    }
}
