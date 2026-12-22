package com.faire.core.event

import com.faire.core.event.entityset.publishableEntityMappings
import com.faire.core.observability.invariant.Invariant
import com.faire.persistence.DbEntity
import com.faire.persistence.entityset.EntitySet
import com.faire.persistence.entityset.createEntitySet

object TestPublishableEntitySet {
    fun create(
        entities: Set<Class<out DbEntity>>,
        invariantFactory: Invariant.Factory,
    ): EntitySet {
        return createEntitySet(
            entities = entities,
            membershipContributors = setOf(),
            mappings = publishableEntityMappings(),
            invariantFactory = invariantFactory,
        )
    }
}
