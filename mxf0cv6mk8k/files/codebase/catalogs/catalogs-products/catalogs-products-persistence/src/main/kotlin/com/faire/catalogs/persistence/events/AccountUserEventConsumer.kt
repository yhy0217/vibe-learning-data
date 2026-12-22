package com.faire.catalogs.persistence.events

import com.faire.catalogs.persistence.queries.CatalogAccountUserQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogAccountUser
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.users.AccountUserEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@Singleton
internal class AccountUserEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogAccountUser, AccountUserEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: AccountUserEvent,
    ): DbCatalogAccountUser? {
        return CatalogAccountUserQueries.findByTokenOrNull(session, event.token)
    }
}
