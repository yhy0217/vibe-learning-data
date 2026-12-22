package com.faire.core.event

/**
 * This annotation is used on a [PublishableEntity] when you're updating the entity to have a new [@Id] field.
 *
 * Both [@Id] and [@MigratingId] will be included in the [EntityDescriptor] for the entity in the
 * [EntityChangedEventJob].
 *
 * Rough steps:
 *  1. Tag the field on the [PublishableEntity] you want to change the @Id to with @MigratingId.
 *  2. Deploy and wait for rollback safety.
 *  3. Swap the @Id and @MigratingId annotations on the [PublishableEntity].
 *  4. Deploy and wait for rollback safety.
 *  5. Remove the @MigratingId annotation (and optionally the field).
 *
 */
@Target(allowedTargets = [AnnotationTarget.FIELD])
@Retention(AnnotationRetention.RUNTIME)
annotation class MigratingId
