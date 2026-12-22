package com.faire.core.event

import com.faire.api.requireRequest
import com.faire.persistence.DbEntity
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.Transactor
import com.faire.persistence.entityset.AllBoundEntitiesKey

@OptIn(PersistenceInternal::class)
internal object PublishableEntityBackfillTransactorResolver {
    fun resolve(
        multiTransactorUtil: MultiTransactorUtil,
        defaultTransactor: Transactor,
        entityClass: Class<out DbEntity>,
    ): Transactor = multiTransactorUtil.getOwningTransactor(entityClass) ?: defaultTransactor

    fun requireMapped(transactor: Transactor, entityClass: Class<out DbEntity>) {
        requireRequest(entityClass in transactor.entitySet().entities(AllBoundEntitiesKey)) {
            "${entityClass.name} is not mapped by the transactor this backfill reads through. If a custom " +
                "transactor owns it, list it in that entities module's ownedPublishableEntities."
        }
    }
}
