package com.faire.settings

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.proto.data.PayoutTermEnum.PayoutTerm
import com.faire.proto.shipping.api.BrandShippingAutoReimbursementPolicyExpansionCohortResolution.Resolution
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.ADMIN_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ShipmentSetting : ObjectSettingsCollectionDefinition(ProductArea.SHIPPING) {
    val MINIMUM_CUSTOMS_VALUE_FOR_CURRENCY: ConfigurationSetting<Long, Token<BRAND>> by configuration(
        identifierType = BrandToken,
        docs = """
            Get minimum customs value for shipping based on brand currency.
        """.trimIndent(),
        defaultValue = 1L,
    )

    val UPDATE_SHIPMENT_TASK_BATCH_SIZE_220829: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Page size for TimeRangedUpdateShipmentJob when scanning shipments to refresh.
            Keep this modest so a single page query stays well under MySQL RO wait_timeout (~5m).
        """.trimIndent(),
        defaultValue = 200,
    )

    val ABANDON_SHIPMENTS_AFTER_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        |Stop attempting to update shipments via easypost after a certain number of days
        |
        """.trimMargin(),
        defaultValue = 90,
    )

    val ENABLE_SHIPPING_RATES_DATA_COLLECTION by configuration(
        identifierType = NoIdentifier,
        docs = "If true, we will collect shipping rates data for training our own shipping rate prediction model",
        defaultValue = false,
        defaultTestValue = true,
    )

    val FREE_DUTIES_PROMO_USE_DDP_FLOW_AUDIENCE_V2: ConfigurationSetting<Boolean, Country> by configuration(
        identifierType = SettingIdentifierType.CountryAlpha3,
        docs = """
        |Based on the brand's country, controls whether a particular retailer will experience the free duties DDP flow 
        |when they place an international order that's fulfilled using Ship with Faire. In the DDP flow, instead of 
        |giving a discount on the order to offset the cost of duties, Faire tells FedEx to charge Faire directly 
        |for duties and import VAT.
        """.trimMargin(),
        defaultValue = false,
        defaultTestValue = false,
        productArea = ProductArea.DUTIES,
    )

    val THIRD_PARTY_BILLING_ORDER_TO_SHIPPING_STATE_DELAYED_HOURS: ConfigurationSetting<Int, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = """
        https://www.notion.so/faire/SwF-Requirement-Third-party-billing-Scoping-1812efb5c25a8116ad23d5aedb16c5a0?pvs=4
        Number of hours we delay in publishing the job to update the brand order to the SHIPPED state.
            """.trimIndent(),
            defaultValue = 12,
        )

    val THIRD_PARTY_BILLING_ORDER_TO_SHIPPED_STATE_DELAYED_HOURS_BY_PAYOUT_TERM:
        ConfigurationSetting<Map<PayoutTerm, Int>, Unit> by configuration(
            identifierType = NoIdentifier,
            docs = """
        https://www.notion.so/faire/SwF-Requirement-Third-party-billing-Scoping-1812efb5c25a8116ad23d5aedb16c5a0?pvs=4
        Number of hours we delay in publishing the job to update the brand order to the SHIPPED state.
            """.trimIndent(),
            defaultValue = mapOf(),
        )

    val ENABLE_DIRECT_CARRIER_TRACKING_URLS_260827: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
        Kill switch for replacing EasyPost tracking URLs with direct UPS/FedEx/USPS carrier
        tracking pages at read time. When OFF, UPS/FedEx/USPS keep the original EasyPost URL
        while other third-party mapped carriers continue to replace. When ON, UPS-family,
        FedEx, and USPS resolve to carrier-native tracking URLs.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-27",
    )

    val SHIPMENT_ISSUE_DETECT_ENABLED_260310: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
            Controls whether shipment issue detection logic runs when processing Easypost tracking webhook events.
            eng design: https://www.notion.so/faire/Smarter-Shipping-Signals-Eng-Design-31a2efb5c25a80c094cbfa195d7659ed?source=copy_link
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-10",
        productArea = ProductArea.CX_FOUNDATIONS,
    )

    val SHIPMENT_ISSUE_ALERTS_DISPLAY_ENABLED_260310: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = """
            A/B test for displaying duties and return-to-sender alerts on the retailer orders pages.
            When enabled, retailers see alerts when duties/taxes are required on their orders and when a shipment
            is returned to sender.
            eng design: https://www.notion.so/faire/Smarter-Shipping-Signals-Eng-Design-31a2efb5c25a80c094cbfa195d7659ed?source=copy_link
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-10",
        productArea = ProductArea.CX_FOUNDATIONS,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB),
    )

    val SHIPMENT_ISSUE_ALERTS_DISPLAY_ENABLED_V2_260413: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = """
            A/B test for displaying duties and return-to-sender alerts on the retailer orders pages.
            When enabled, retailers see alerts when duties/taxes are required on their orders and when a shipment
            is returned to sender.
            eng design: https://www.notion.so/faire/Smarter-Shipping-Signals-Eng-Design-31a2efb5c25a80c094cbfa195d7659ed?source=copy_link
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-10",
        productArea = ProductArea.CX_FOUNDATIONS,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, SESSION_RECORDING_WEB),
    )

    val THIRD_PARTY_BILLING_SUNSET_BANNER_260813: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = "Controls the Third Party Billing sunset banner for enrolled brands.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-14",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val THIRD_PARTY_BILLING_SUNSET_260805: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
        Brand-scoped kill switch for Third Party Billing (3PB) on UPS and FedEx. When true, 3PB is sunset
        for the brand; when false, the brand is exempt and may continue using 3PB during wind-down.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-14",
    )

    val ENABLE_FEDEX_PICKUP_AVAILABILITIES_261204: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
        When enabled, the brand portal pickup form offers the pickup dates and times that FedEx reports as
        available for the pickup address, instead of the default weekday rules.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-30",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val AUTO_REIMBURSEMENT_POLICY_EXPANSION_UX_260925: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
        Controls temporary Wave 3 auto-reimbursement policy expansion copy and education in the brand portal.
        This is independent from the reimbursement calculation policy so the UX can be retired separately.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-31",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val AUTO_REIMBURSEMENT_POLICY_EXPANSION_COHORT_RESOLUTION:
        ConfigurationSetting<Resolution, Token<BRAND>> by configuration(
            identifierType = BrandToken,
            docs = """
            Resolves a brand's Wave 3 cohort from DbBrand.firstActiveAt by default. Test segments can instead force
            the before- or after-effective-date cohort. SWF-targeted brands remain in the SWF_TARGETED cohort
            regardless of this setting.
            """.trimIndent(),
            defaultValue = Resolution.RESOLVE_BY_ACTIVATION_DATE,
        )

    val AUTO_REIMBURSEMENT_AUTO_ENROLL_260901: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
        Kill switch for auto-enrolling US brands onto auto-reimbursement profiles.
        When off, brand-activation and FbF-status consumers do not write profiles.
        The catalog backfill does not read this setting and uses Backfila dryRun instead.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
    )

    val UPS_LEAD_TN_SFTP_INPUT_UPLOAD_DELAY_HOURS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Minimum age in hours of a UPS lead tracking number input before it is uploaded to SFTP.",
        defaultValue = 1,
    )

    val BUY_AND_CREATE_RETURN_SHIPMENTS_TIMEOUT_SECONDS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        How long the monolith waits for the shipping service's BuyAndCreateReturnShipments RPC, which buys a return
        label through EasyPost, before giving up. A shorter remaining request deadline still wins, so endpoints that
        buy the label inside a web request must keep a deadline that leaves room for this on top of their other work.
        """.trimIndent(),
        defaultValue = 60L,
    )

    val USE_SHIPPING_SERVICE_FOR_SET_SEND_REMINDERS_260514: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
            When enabled, the admin UI routes POST .../set-send-reminders to the shipping
            service WebAction (`/api/v3/shipping/shipments/{token}/set-send-reminders`) instead
            of the monolith JAX-RS endpoint (`/api/v3/shipments/{token}/set-send-reminders`).
            Both endpoints are wire-compatible; this is a pure routing toggle.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        exposeToPages = exposeToPages(PUBLIC, ADMIN_WEB),
        notifyAfter = "2027-05-14",
        productArea = ProductArea.SHIPPING_SERVICE_EXTRACTION,
    )
}

enum class ShippingServiceClientMode {
    BACKEND_MONOLITH,
    RPC,
    DARK_READ,
}
