package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingHashOverride
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.VISITOR_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutBrandPageSettings : ObjectSettingsCollectionDefinition(ProductArea.LOGGED_IN_HOMEPAGE) {
    val R2B_STAGING_BYML_STUB_ENABLED: ConfigurationSetting<Boolean, Token<RETAILER>> by configuration(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Staging-only test aid for the R2B referral tile: when true, the brand page Brands You May Like " +
            "carousel shows brands from a plain SearchBrands lookup instead of embedding-based recommendations, " +
            "because staging has no brand embeddings. Ignored outside staging.",
        defaultValue = false,
        productArea = ProductArea.R2B_REFERRALS,
    )

    val BRAND_PAGE_BUY_FROM_SAMPLES_LAYOUT_ELEMENT_TYPE:
        ConfigurationSetting<LayoutElement.Type, RetailerSessionData> by configuration(
            identifierType = SettingIdentifierType.RetailerTokenInSession,
            docs = "If true, use HIGHLIGHTED_PRODUCTS_CAROUSEL for the Buy From Samples carousel in brand page",
            defaultValue = BUY_FROM_SAMPLES_CAROUSEL,
            defaultTestValue = HIGHLIGHTED_PRODUCTS_CAROUSEL,
            recordAccessInActionMetadata = true,
        )

    val BRAND_PAGE_GRID_INFINITE_SCROLL_260827: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "A/B experiment for how the brand page grid loads pages beyond the first. When on, the grid's " +
            "FilterablePaginatedSection is served with an automatic PageFetchMode, so clients keep loading " +
            "pages as the retailer scrolls. When off, the section is served with an on-demand PageFetchMode, " +
            "so the retailer taps a load-more control for each page.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-27",
        productArea = ProductArea.BRAND_PAGE,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(
            PUBLIC,
            RETAILER_IOS,
            RETAILER_ANDROID,
            RETAILER_WEB,
            VISITOR_WEB,
            SESSION_RECORDING_WEB,
        ),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("relaunch_261202"),
    )

    val IMMERSIVE_BRAND_TILE_BYML_XP_261124: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "A/B experiment for the brand tile in the brand page Brands You May Like carousel. Treatment " +
            "renders each brand as an ImmersiveBrandTile; control keeps the current brand tile. Read without " +
            "assignment; clients assign it when the carousel is viewed.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-24",
        productArea = ProductArea.DISCOVERY_RECOMMENDATIONS,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC),
    )
}
