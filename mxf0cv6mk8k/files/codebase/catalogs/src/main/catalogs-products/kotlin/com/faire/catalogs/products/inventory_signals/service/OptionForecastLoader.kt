package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads each option's demand forecast in one batched read, or none with the killswitch off.
 * Throws when the DynamoDB read fails.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class OptionForecastLoader @Inject constructor(
    private val settings: Settings,
    private val forecastProvider: OptionWeeklyDemandForecastDynamoBackedDataProvider,
) {
    fun load(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, OptionWeeklyDemandForecast?> {
        if (productOptionTokens.isEmpty()) return mapOf()

        if (!settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817)) {
            return productOptionTokens.associateWith { null }
        }
        return forecastProvider.getForecasts(productOptionTokens)
    }
}
