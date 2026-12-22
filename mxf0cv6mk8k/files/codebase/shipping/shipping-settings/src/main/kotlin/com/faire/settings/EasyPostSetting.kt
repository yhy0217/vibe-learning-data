package com.faire.settings

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.proto.ProductArea.SHIPPING
import com.faire.proto.easypost.EasyPostCarrierAccount
import com.faire.proto.easypost.EasyPostRateInflation
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.shipments.ShipmentCarrier

object EasyPostSetting : ObjectSettingsCollectionDefinition(SHIPPING) {

    val CARRIER_WITH_SELECTED_RATE_DUPLICATION: ConfigurationSetting<List<String>, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        |Toggle easypost selected_rate_averaging logic
        |
        """.trimMargin(),
        defaultValue = listOf(ShipmentCarrier.UPS.easyPostName, ShipmentCarrier.DHL_EXPRESS.easyPostName),
    )

    val EASYPOST_CARRIER_ACCOUNTS_V2: ConfigurationSetting<List<EasyPostCarrierAccount>, Country> by configuration(
        identifierType = SettingIdentifierType.CountryAlpha3,
        docs = "Geo-based setting used to configure which carrier accounts to use for which region.",
        defaultValue = listOf(),
    )

    val EASY_POST_RATE_INFLATION: ConfigurationSetting<Map<EasyPostRateInflation, Long>, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        |This setting controls the rate inflation for different carriers. This setting was initially created to inflate
        |UPS US originated rates to increase the shipping cost for retailers. This was done to increase the number of
        |FedEx shipments to not fall behind on our FedEx volume commitment. Under the hood, this inflation takes place
        |in EasyPostShippingClient right when we get a response from Easy Post before any margin or adjustments.
        |https://www.notion.so/faire/FedEx-and-UPS-competitive-strategy-e3b761b44e2a493c935b2dd41a50a50a
        """.trimIndent(),
        defaultValue = mapOf(),
    )

    val ENABLE_FUZZY_BRAND_PROVIDED_SHIPPING_PROVIDER_MATCH_260731: FeatureToggleSetting<Boolean, Token<SHIPMENT>>
        by featureToggle(
            identifierType = SettingIdentifierType.ShipmentToken,
            defaultValue = false,
            defaultTestValue = true,
            docs = """
            |When ON, only update a shipment's provider from an EasyPost-inferred carrier if the inferred
            |carrier fuzzy-matches `brandProvidedShippingProviderName`. This allows typo correction while
            |rejecting incorrect carrier remappings.
            """.trimMargin(),
            notifyAfter = "2027-01-31",
        )
}
