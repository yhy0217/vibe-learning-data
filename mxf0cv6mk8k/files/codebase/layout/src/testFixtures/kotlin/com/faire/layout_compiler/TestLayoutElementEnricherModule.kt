package com.faire.layout_compiler

import com.faire.core.misk.inject.KAbstractModule
import io.mockk.mockk

/**
 * Test module that provides a relaxed mock [LayoutElementEnricher].
 *
 * Install this in tests that inject [LayoutElementRecommender] subclasses
 * but don't need to test the enrichment flow.
 */
object TestLayoutElementEnricherModule : KAbstractModule() {
    override fun configure() {
        bind<LayoutElementEnricher>().toInstance(mockk(relaxed = true))
    }
}
