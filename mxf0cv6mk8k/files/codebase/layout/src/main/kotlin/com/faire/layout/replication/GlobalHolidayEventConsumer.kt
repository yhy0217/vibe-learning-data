package com.faire.layout.replication

import com.faire.core.event.ImmutableReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.GlobalHolidayEvent
import com.faire.layout.persistence.DbGlobalHoliday
import com.faire.layout.persistence.DbGlobalHolidayTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GlobalHolidayEventConsumer @Inject constructor() :
    ImmutableReplicatedEntityEventConsumer<DbGlobalHoliday, GlobalHolidayEvent>(logger) {
    override fun getEntityOrNull(
        session: ReadSession,
        event: GlobalHolidayEvent,
    ): DbGlobalHoliday? {
        return session.createYawnCriteria(DbGlobalHolidayTable) { holiday ->
            addEq(holiday.cid.country, event.country)
            addEq(holiday.cid.dateOfHoliday, event.date)
        }.uniqueResult()
    }
}
