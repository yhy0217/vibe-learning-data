package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ExclusivityZoneInformationEvent
import com.faire.layout.persistence.DbExclusivityZoneInformation
import com.faire.layout.persistence.ExclusivityZoneInformationQueries
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityZoneInformationEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbExclusivityZoneInformation, ExclusivityZoneInformationEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: ExclusivityZoneInformationEvent,
    ): DbExclusivityZoneInformation? {
        return ExclusivityZoneInformationQueries.findExclusivityZoneInformationByH3IndexOrNull(
            session = session,
            h3Index = event.h3Index,
            exclusivityZoneVersion = event.exclusivityZoneVersion,
        )
    }
}
