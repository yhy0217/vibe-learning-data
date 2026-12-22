package com.faire.carts.persistence

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.WriteSession

private val logger = Logger.getLogger(ProductArea.CART)

internal interface Syncable<EventType : Any> {
    fun sync(session: WriteSession, event: EventType)
}

internal fun <ChildEntity, KeyType : Any, EventType : Any> syncChildCollection(
    session: WriteSession,
    collection: MutableCollection<ChildEntity>,
    events: Map<KeyType, EventType>,
    childEntityKey: (child: ChildEntity) -> KeyType,
    createChildEntity: (event: EventType) -> ChildEntity,
) where ChildEntity : Syncable<EventType>, ChildEntity : DbEntity {
    val existingChildren = collection.associateBy { childEntityKey(it) }
    val keysToDelete = existingChildren.keys - events.keys
    val childrenToDelete = existingChildren.filterKeys { it in keysToDelete }.values.toSet()

    for ((key, event) in events) {
        val existingChild = existingChildren[key]
        if (existingChild == null) {
            collection.add(createChildEntity(event))
        } else {
            existingChild.sync(session, event)
        }
    }

    if (keysToDelete.isNotEmpty()) {
        logger.info("syncChildCollection: deleting $keysToDelete")
    }

    for (child in childrenToDelete) {
        session.delete(child)
    }
}
