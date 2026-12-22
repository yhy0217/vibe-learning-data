package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object BrandSearchCarouselTagSettings : ObjectSettingsCollectionDefinition(ProductArea.SEARCH) {
    val BRAND_SEARCH_CAROUSEL_TAGS: ConfigurationSetting<Map<String, String>, RetailerSessionData>
        by configuration(
            identifierType = RetailerTokenInSession,
            docs = "Maps a brand token string to a distributor tag text to display next to the " +
                "brand name in the brand search carousel. " +
                "Key is the brand token (e.g. \"b_849n5pbfjm\"), value is the tag text.",
            defaultValue = mapOf(),
            defaultTestValue = mapOf(),
        )

    /**
     * Kill switch for a temporary hack, and expected to be deleted with it. See
     * `BrandSearchDestinationResolver`, which holds the hardcoded brand and collection tokens.
     */
    val ENABLE_BRAND_SEARCH_CAROUSEL_COLLECTION_LINK_260910: FeatureToggleSetting<Boolean, RetailerSessionData>
        by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "When enabled, the brand search carousel for one hardcoded distributor brand links " +
                "to a hardcoded product-based collection instead of that brand's page, and only for " +
                "one hardcoded exact search query. Only read for that one brand and query. " +
                "Short-lived: it is removed together with the hardcoded tokens in " +
                "BrandSearchDestinationResolver.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-10",
        )
}
