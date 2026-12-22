package com.faire.layout.translation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.translations.OnDemandTranslationResult
import com.faire.translations.OnDemandTranslationResultPublisher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Drops on-demand translation results rather than publishing them.
 *
 * The monolith binds the real event-publishing implementation and stays the system of truth for translation
 * write-back. Layout only reaches the publisher on a translation it paid for itself, which on the PDP path today
 * means a request the monolith is already serving for real — so publishing here would write back a second copy
 * of a result the monolith already stored.
 *
 * With the dark-read guard in `RealOnDemandTranslator` this is belt and braces rather than the primary defence:
 * a dark read no longer reaches the vendor call at all. It stays because the guard keys on a request header, and
 * a path that loses that header should degrade to a duplicate translation, not a duplicate write-back.
 *
 * Replace with the real publisher only once Layout is the system of truth for the PDP.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class NoopOnDemandTranslationResultPublisher @Inject constructor() : OnDemandTranslationResultPublisher {
    override fun publish(result: OnDemandTranslationResult) = Unit
}
