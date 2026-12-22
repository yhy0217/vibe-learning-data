package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbGoogleStoreType
import com.faire.layout.persistence.DbGoogleStoreType_DbLocalizedDataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.style_quiz.GoogleStoreTypeLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_STYLE_QUIZ)
internal class GoogleStoreTypeLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbGoogleStoreType.DbLocalizedData, GoogleStoreTypeLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: GoogleStoreTypeLocalizedDataEvent,
    ): DbGoogleStoreType.DbLocalizedData? {
        return session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.googleStoreTypeToken, event.parentToken)
            addEq(localizedData.cid.localeId, event.localeKey)
        }.uniqueResult()
    }
}
