package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object SduiCarouselSetting : ObjectSettingsCollectionDefinition(ProductArea.CART_RECOMMENDATIONS) {
    val SDUI_SLATE_CAROUSEL_261006: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "When on, product carousels built by RecommenderProductCarouselBuilder emit a V2-only " +
            "Slate/Community payload (header from the title, itemsPerView from fractional tiles-per-slide) " +
            "via buildSlateCarousel, with no gen-1 title/subTitle/ctaButton/style/variant fallback. " +
            "Content-sized carousels (null tile width, the mobile-app default) take a Slate sizing of 2.25 " +
            "items on mobile, 4 on tablet, 5 on desktop and 6 on xLarge. When off, all carousels stay on gen-1. " +
            "Clients branch on itemsPerView; they do not read this setting.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-06",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )
}
