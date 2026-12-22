package com.faire.layout.persistence

import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ExclusivityZoneInformationQueries :
    EntityQueries<DbExclusivityZoneInformation>(DbExclusivityZoneInformation::class.java) {
    fun findExclusivityZoneInformationByH3IndexOrNull(
        session: ReadSession,
        h3Index: String,
        exclusivityZoneVersion: Int = 1,
    ): DbExclusivityZoneInformation? {
        return session.createYawnCriteria(DbExclusivityZoneInformationTable) { exclusivityZoneInfo ->
            addEq(exclusivityZoneInfo.h3Index, h3Index)
            addEq(exclusivityZoneInfo.exclusivityZoneVersion, exclusivityZoneVersion)
        }.uniqueResult()
    }
}
