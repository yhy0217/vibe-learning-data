package com.faire.layout

import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.TestLocalizationDynamoModule
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import com.google.inject.util.Modules

/**
 * Replaces the production Dynamo localization bindings installed by [LayoutLocalizationModule] with the
 * in-memory table, so integration tests exercise the real read path against a fake store.
 *
 * The accessor is bound through [FailableLocalizationDataAccessor] so tests can make the Dynamo read throw
 * on demand; it delegates to the real one until a test flips the switch.
 */
internal object TestLayoutLocalizationModule : Module by
Modules.override(TestLocalizationDynamoModule).with(
    object : KAbstractModule() {
        override fun configure() {
            bind<LocalizationDataAccessor>().to<FailableLocalizationDataAccessor>()
        }
    },
)
