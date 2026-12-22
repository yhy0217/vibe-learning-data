package com.faire.misk.common

import com.faire.core.event.PublishableEntity
import com.faire.core.inject.getInstance
import com.faire.persistence.CustomTransactorId
import com.faire.persistence.DbEntity
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.Transactor
import com.faire.persistence.entityset.AllBoundEntitiesKey
import com.google.inject.ConfigurationException
import com.google.inject.Injector
import org.assertj.core.api.Assertions.assertThat

object PublishableEntityOwnershipDetector {
    @OptIn(PersistenceInternal::class)
    fun assertNoMissingOwnership(injector: Injector) {
        val (multiTransactorUtil, defaultTransactor) = try {
            injector.getInstance<MultiTransactorUtil>() to injector.getInstance<Transactor>()
        } catch (_: ConfigurationException) {
            return
        }
        val failures = detectMissingOwnership(
            defaultTransactorEntities = defaultTransactor.entitySet().entities(AllBoundEntitiesKey),
            customTransactorEntities = multiTransactorUtil.getAllCustomTransactors()
                .mapValues { (_, transactor) -> transactor.entitySet().entities(AllBoundEntitiesKey) },
            ownedEntities = multiTransactorUtil.getOwnedEntities(),
        )

        assertThat(failures)
            .withFailMessage {
                "PublishableEntityBackfill reads through the default transactor unless a custom transactor " +
                    "owns the entity. List each PublishableEntity that is registered only on a custom " +
                    "transactor in that entities module's ownedPublishableEntities:\n" +
                    failures.joinToString("\n")
            }
            .isEmpty()
    }

    fun detectMissingOwnership(
        defaultTransactorEntities: Set<Class<out DbEntity>>,
        customTransactorEntities: Map<CustomTransactorId, Set<Class<out DbEntity>>>,
        ownedEntities: Map<Class<out DbEntity>, CustomTransactorId>,
    ): List<String> {
        val unownedFailures = customTransactorEntities.flatMap { (customTransactorId, entities) ->
            entities
                .filter { it.isPublishableEntity() && it !in defaultTransactorEntities && it !in ownedEntities }
                .map { entity ->
                    "${entity.name} is registered on $customTransactorId but not on the default transactor; " +
                        "list it in ownedPublishableEntities"
                }
        }
        val invalidOwnershipFailures = ownedEntities.mapNotNull { (entity, customTransactorId) ->
            when {
                !entity.isPublishableEntity() ->
                    "${entity.name} is in ownedPublishableEntities but is not a PublishableEntity"
                customTransactorId !in customTransactorEntities ->
                    "${entity.name} is owned by $customTransactorId, which this service does not install"
                else -> null
            }
        }
        return (unownedFailures + invalidOwnershipFailures).sorted()
    }

    private fun Class<out DbEntity>.isPublishableEntity(): Boolean =
        PublishableEntity::class.java.isAssignableFrom(this)
}
