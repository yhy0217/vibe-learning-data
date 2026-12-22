package com.faire.carts.replication

import com.faire.carts.persistence.DbGlobalHoliday
import com.faire.carts.persistence.DbGlobalHolidayTable
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.GlobalHolidayEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class GlobalHolidayEventConsumer @Inject constructor(
    private val transactor: Transactor,
) : SingleEventConsumer<GlobalHolidayEvent> {
    override fun consume(event: GlobalHolidayEvent) {
        transactor.callPrimary { session ->
            val exists = session.createYawnCriteria(DbGlobalHolidayTable) { globalHoliday ->
                addEq(globalHoliday.country, event.country)
                addEq(globalHoliday.dateOfHoliday, event.date)
            }
                .exists()

            if (exists) return@callPrimary

            DbGlobalHoliday.Factory.create(
                session = session,
                country = event.country,
                date = event.date,
                holidayName = event.holidayName,
                version = event.version,
            )
        }
    }
}
