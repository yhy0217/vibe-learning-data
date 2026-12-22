package com.faire.carts

import com.faire.core.localization.persistence.TestLocalizationCachingDynamoModule
import com.faire.core.misk.inject.KAbstractModule

internal object TestCartsLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(TestLocalizationCachingDynamoModule)
    }
}
