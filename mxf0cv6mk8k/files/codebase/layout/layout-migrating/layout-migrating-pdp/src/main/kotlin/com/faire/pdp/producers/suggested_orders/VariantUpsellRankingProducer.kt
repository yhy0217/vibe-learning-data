package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
class VariantUpsellRankingProducer @Inject internal constructor(
    private val variantUpsellRankingDynamoBackedDataProvider: VariantUpsellRankingDynamoBackedDataProvider,
    private val settings: Settings,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(100)

    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        sessionData: SessionData,
    ): VariantUpsellRanking? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (!settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727)) return null
        if (!settings.get(retailerSessionData, VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020)) return null

        return variantUpsellRankingDynamoBackedDataProvider.getRanking(productToken)
            ?.takeIf { it.styles.isNotEmpty() }
    }
}
