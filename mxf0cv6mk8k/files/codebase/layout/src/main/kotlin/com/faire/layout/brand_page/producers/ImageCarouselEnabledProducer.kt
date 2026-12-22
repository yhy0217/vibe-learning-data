package com.faire.layout.brand_page.producers

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ImageCarouselEnabledProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): Boolean {
        return RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) }
            ?: false
    }
}
