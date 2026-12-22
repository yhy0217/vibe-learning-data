package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductCollection
import com.faire.carts.persistence.DbProductPrepackFlattened
import com.faire.carts.persistence.DbProductPrepackFlattenedTable
import com.faire.carts.v2.CartPrepackStructure
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.TokenType.PREPACK
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductCollectionEventConsumer @Inject internal constructor(
    private val dbProductPrepackFlattenedFactory: DbProductPrepackFlattened.Factory,
) : BatchReplicatedExposedEntityEventConsumer<DbProductCollection, ProductCollectionEvent, PREPACK>() {
    override fun shouldConsume(event: ProductCollectionEvent): Boolean {
        return super.shouldConsume(event) && (event.type == ProductCollection.Type.PREPACK)
    }

    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbProductCollection>,
        events: Collection<ProductCollectionEvent>,
    ) {
        val eventsByToken = events.associateBy { it.token }
        storeFlattened(
            session = session,
            structures = dbEntities.map { CartPrepackStructureMapper.fromEvent(eventsByToken.getValue(it.token)) },
        )
    }

    private fun storeFlattened(session: WriteSession, structures: Collection<CartPrepackStructure>) {
        if (structures.isEmpty()) return

        val dbFlattenedByToken = structures.asSequence()
            .map { it.token }
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductPrepackFlattenedTable) { prepacks ->
                    addIn(prepacks.token, chunk)
                }.list()
            }
            .associateBy { it.token }

        for (structure in structures) {
            val dbFlattened = dbFlattenedByToken[structure.token]
            if (dbFlattened != null) {
                dbFlattened.cartPrepackStructure = structure
                session.update(dbFlattened)
            } else {
                dbProductPrepackFlattenedFactory.create(session, structure)
            }
        }
    }
}
