package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.inject.AssistedFactoryModule
import com.faire.core.misk.inject.KAbstractModule

internal object BrandPosProductContentSyncModule : KAbstractModule() {
    override fun configure() {
        install(AssistedFactoryModule<ShopifyToFaireImageMatcher.Factory>())
    }
}
