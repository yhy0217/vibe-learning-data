package com.faire.core.event

import com.faire.persistence.DbEntity
import com.google.inject.Module

@Suppress("FunctionName") // Acts as a class definition
fun <E> PublishableEntityModule(entity: Class<out E>): Module where E : PublishableEntity<Event>, E : DbEntity {
    return publishableEntityGuiceModule(
        PublishableEntityEventTypeResolver.resolve(
            entityClass = entity,
            publishableInterface = PublishableEntity::class.java,
            eventBound = Event::class.java,
        ),
    )
}

@Suppress("FunctionName") // Acts as a class definition
inline fun <reified E> PublishableEntityModule(): Module where E : PublishableEntity<Event>, E : DbEntity {
    return PublishableEntityModule(E::class.java)
}
