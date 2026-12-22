package com.faire.video.product_based_collections

import com.faire.core.misk.inject.KAbstractModule
import com.faire.video.VideoFeature

object ProductBasedCollectionVideoModule : KAbstractModule() {

    override fun configure() {
        bindSet<VideoFeature> {
            to<ProductBasedCollectionVideoFeature>()
        }
    }
}
