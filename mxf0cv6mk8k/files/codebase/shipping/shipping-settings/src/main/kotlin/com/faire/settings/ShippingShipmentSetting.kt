package com.faire.settings

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.dhl.PickupWindowBounds
import com.faire.proto.shipping.DtfBillingAccountIdEnum.DtfBillingAccountId
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingIdentifierType.CountryAlpha3
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.VISITOR_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ShippingShipmentSetting : ObjectSettingsCollectionDefinition(ProductArea.SHIPPING) {
    /**
     * Staging/prerelease only. When true, we create real EasyPost/Sapient trackers for carrier
     * *test* tracking codes (e.g. EasyPost "EZ..." codes) so shipment statuses transition like they
     * do in production. Non-test codes are never tracked in these environments regardless of this
     * value.
     */
    val CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        |Staging/prerelease only: create real trackers for carrier test tracking codes
        |(e.g. EasyPost EZ codes) so statuses transition like prod.
        """.trimMargin(),
        defaultValue = true,
    )

    val HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
        When true, ShipmentAdvancer.advanceToCostsFinalized only sets SHIPMENT_COSTS_FINALIZED if the state machine
        reports the transition as valid; an invalid transition leaves the state unchanged and is logged. When false,
        the state is set regardless of the transition result.
        """.trimIndent(),
        notifyAfter = "2027-06-17",
        defaultValue = false,
        defaultTestValue = true,
    )

    val DTF_BILLING_ACCOUNTS_BY_DESTINATION: ConfigurationSetting<Set<DtfBillingAccountId>, Country> by configuration(
        identifierType = CountryAlpha3,
        docs = """
        Faire accounts that DTF-billed-to-Faire labels bill duties, taxes and fees to, by destination country.
        Each id names a DtfBillingAccount. Each carrier is requested with the account listed for it, so list at most
        one account per carrier; a carrier with no account is not requested. Streamlined DTF invoice ingestion accepts
        every DtfBillingAccount, so any account listed here also has its invoices ingested.
        """.trimIndent(),
        defaultValue = DtfBillingAccount.defaultForEveryDestination,
        productArea = ProductArea.DUTIES,
    )

    val MAX_INTERNATIONAL_SHIPPING_DUTIES_COST_CENTS_220406: ConfigurationSetting<FaireMoney, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        Setting used to fix the maximum duties cost associated with international shipping.
        """.trimIndent(),
        defaultValue = moneyOf(800_00L, CurrencyUnit.USD),
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val EASYPOST_SHIPPING_INSURANCE_CLAIM_FORM_LINK: ConfigurationSetting<String, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = """
        |Link to the easypost insurance claim google form
        |
            """.trimMargin(),
            defaultValue =
            "https://docs.google.com/forms/d/e/1FAIpQLSfptruFTsLSkL2T3xi50m3BZn6xFHApbliZqucpIxSYqVXEvA/viewform",
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        )

    val EASYPOST_SHIPPING_INSURANCE_TOS_LINK: ConfigurationSetting<String, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = """
        |Link to the easypost insurance Terms of Service
        |
            """.trimMargin(),
            defaultValue = "https://www.easypost.com/legal/shipping-insurance",
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        )

    val EASYPOST_END_SHIPPER_PER_BRAND_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        When true, a brand's EasyPost EndShipper (USPS PCID) is looked up by brand token only, so one
        EndShipper is reused across all of the brand's US ship-from addresses. When false, the legacy
        lookup keys on (brand token, ship-from address token) and registers a new EndShipper for each
        address.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
    )

    val ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129: FeatureToggleSetting<Boolean, Token<BRAND>> by
        featureToggle(
            identifierType = BrandToken,
            docs = """
            |When ON, a shipment written with no provider and a brand-provided carrier name that matches a carrier
            |valid for its shipment type (parcel or pallet) gets its provider set to that carrier, on both create
            |and update. The typed name is kept. When OFF, the provider stays null for typed names.
            """.trimMargin(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-05-31",
        )

    val ENABLE_XB_DOCUMENT_UPLOAD: ConfigurationSetting<Boolean, Token<BRAND>> by configuration(
        identifierType = BrandToken,
        docs = "Enables brands to upload documents required at customs when using Ship with Faire",
        defaultValue = false,
        defaultTestValue = true,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val SWF_XB_DOCUMENT_UPLOAD_CARRIERS: ConfigurationSetting<Set<ShipmentDocument.Carrier>, Token<BRAND>> by
        configuration(
            identifierType = BrandToken,
            docs = "List of carriers that support document upload",
            defaultValue = setOf(),
            defaultTestValue = setOf(
                ShipmentDocument.Carrier.UPS,
                ShipmentDocument.Carrier.DHLEXPRESS,
            ),
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        )

    val SOYO_THIRD_PARTY_TRACKING_URL_CARRIERS: ConfigurationSetting<List<ShipmentTrackingCarrier>, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = "List of shipment carriers that have third-party tracking URLs to override for SOYO shipments",
            defaultValue = listOf(),
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_ANDROID, RETAILER_IOS, VISITOR_WEB),
        )

    val THIRD_PARTY_INTEGRATED_CARRIERS:
        ConfigurationSetting<List<ShipmentTrackingCarrier>, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = "List of shipment carriers whose tracking services are integrated with the vendor",
            defaultValue = listOf(),
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_ANDROID, RETAILER_IOS, VISITOR_WEB),
        )

    val FEDEX_EUROPE_ACCOUNT_NUMBERS_BY_COUNTRY: ConfigurationSetting<Map<String, String>, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        FedEx account numbers (EAN) used for European pickups, keyed by ISO 3166 alpha-3 country code
        of the pickup address (e.g. "ITA" to "123456789"). Only the credentials are secrets.
        """.trimIndent(),
        defaultValue = mapOf(),
    )

    val BAD_WEIGHT_BANNER_THRESHOLDS_BPS: ConfigurationSetting<Map<String, Long>, Token<BRAND>> by configuration(
        identifierType = BrandToken,
        defaultValue = mapOf(
            "lowerBoundBps" to 5_00L,
            "upperBoundBps" to 5_00L,
        ),
        docs = """
        Thresholds for the bad weight banner in BPS. If the weight of the order is outside of the
        range defined by these thresholds, the banner will be displayed.
        """.trimIndent(),
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val FRANCE_DHL_PICKUP_WINDOW_OVERRIDE: ConfigurationSetting<PickupWindowBounds, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        France cannot set arbitrary pickup windows. This setting controls the start and end of our supported window.
        """.trimIndent(),
        defaultValue = PickupWindowBounds(13, 18),
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )
}
