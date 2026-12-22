package com.faire.core.event.entityset

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.entityset.EntityMapping

object PublishableEntitySetContributorsModule : KAbstractModule() {
    override fun configure() {
        bindSet<EntityMapping<*, *>> {
            for (mapping in publishableEntityMappings()) {
                toInstance(mapping)
            }
        }
    }
}
