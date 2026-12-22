package com.faire.carts.migrating

import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

/**
 * Settings read by cart-summary code that both the monolith and the extracted carts service run
 * during the cutover. Anything here is expected to be gone, or to have moved to [com.faire.carts
 * .CartSetting], once the monolith stops serving the cart and checkout summary endpoints.
 */
object CartsMigratingSetting : ObjectSettingsCollectionDefinition(CART) {

    val ENABLE_COMBINED_DTFS_UX_260727: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = """
            Experiment: combined "Est. duties, VAT & fees" DTF order-summary UX (single combined line,
            below-total placement, learn-more modal). Control = current experience.

            https://app.notion.com/p/39f2efb5c25a80d69497eaa61d401885
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-27",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val ENABLE_SALES_TAX_CONSUMABLE_TOOLTIP_260305: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When enabled, shows the consumable sales tax tooltip in cart.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-06-01",
    )

    val SALES_TAX_CONSUMABLE_TOOLTIP_DAYS_AFTER_SIGNUP: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days until retailer first sign-up to show the business-use tooltip for taxes in cart.",
        defaultValue = 14L,
    )

    val SHADOW_READ_CHECKOUT_SUMMARY_FROM_CARTS_261130: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = """
            Server-side shadow read for the monolith's GET /api/v2/carts/{cart_token}/checkout-summary. When on for a
            retailer, the monolith still serves its own response, then calls the carts service GetCheckoutSummary RPC
            in the background and records the differences by category. The rollout percentage is the sampling rate
            over retailers, and turning it off is the kill switch.

            Every comparison diverges until the carts checkout summary graph is wired. Keep production at 0% until the
            checkout summary dark-read guards have merged.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
    )
}
