package com.faire.core.event

import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * CRDB-backed [BatchReplicatedExposedEntityEventConsumer] for dual-DB services.
 *
 * Uses the [@CrdbReadWrite][CrdbReadWrite] [Transactor] provided by
 * [com.faire.persistence.TransactorRouterModule] (e.g. via FaireMiskDualDbModule), instead of the
 * unqualified [Transactor] which routes through [com.faire.persistence.TransactorRouter].
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
open class CrdbBatchReplicatedExposedEntityEventConsumer<T, E, TT : TokenType> @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<T, E, TT>()
    where E : VersionedEntityEvent,
          E : ExposedEntityEvent<TT>,
          T : DbReplicatedEntity<E>,
          T : DbExposedEntity<TT> {
    @Inject
    @CrdbReadWrite
    override lateinit var transactor: Transactor
}
