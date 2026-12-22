package com.faire.backfila.client.internal

import app.cash.backfila.client.spi.BackfillBackend
import app.cash.backfila.client.spi.BackfillRegistration
import com.faire.backfila.client.MovedFrom
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import app.cash.backfila.client.spi.BackfillOperator as SpiBackfillOperator

private val logger = Logger.getLogger(ProductArea.BACKFILA)

@Singleton
@TagProductArea(ProductArea.BACKFILA)
internal class MovedBackfillFallbackBackend @Inject constructor(
    private val allBackends: Provider<Set<BackfillBackend>>,
) : BackfillBackend {
    override fun backfills(): Set<BackfillRegistration> = setOf()

    override fun create(backfillName: String): SpiBackfillOperator? {
        val otherBackends = allBackends.get().filter { it !== this }
        val registeredNames = otherBackends.flatMap { backend -> backend.backfills().map { it.name } }
        val previousNamesByRegisteredName = registeredNames.associateWith { previousNamesOf(it) }

        val resolvedName = BackfillNameResolver.resolve(previousNamesByRegisteredName, backfillName) ?: return null
        logger.warn("Backfill $backfillName is not registered, running $resolvedName which declares it in @MovedFrom")
        return otherBackends.firstNotNullOfOrNull { it.create(resolvedName) }
    }

    private fun previousNamesOf(registeredName: String): Set<String> {
        val backfillClass = try {
            Class.forName(registeredName)
        } catch (_: ClassNotFoundException) {
            return setOf()
        }
        return backfillClass.getAnnotation(MovedFrom::class.java)?.previousNames?.toSet() ?: setOf()
    }
}
