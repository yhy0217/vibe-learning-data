package com.faire.misk.web

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Key
import jakarta.inject.Inject
import misk.Action
import misk.scope.SeedDataTransformer
import misk.web.PathPattern
import misk.web.WebActionSeedDataTransformerFactory

/**
 * This will run the [SeedDataTransformers] that are meant for [ActionScoper] for
 * ALL misk web actions.
 */
class MiskActionScoperShimModule : KAbstractModule() {
    override fun configure() {
        multibind<WebActionSeedDataTransformerFactory>().to<ActionScoperShimTransformerFactory>()
    }

    class ActionScoperShimTransformerFactory @Inject internal constructor(
        private val seedDataTransformers: List<SeedDataTransformer>,
    ) : WebActionSeedDataTransformerFactory {
        override fun create(
            pathPattern: PathPattern,
            action: Action,
        ): SeedDataTransformer {
            return object : SeedDataTransformer {
                override fun transform(seedData: Map<Key<*>, Any?>): Map<Key<*>, Any?> {
                    return seedDataTransformers.fold(seedData) { seedData, transformer ->
                        transformer.transform(seedData)
                    }
                }
            }
        }
    }
}
