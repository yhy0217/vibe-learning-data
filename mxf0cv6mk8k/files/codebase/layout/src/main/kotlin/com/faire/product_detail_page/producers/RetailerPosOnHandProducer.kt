package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.persistence.RetailerPosLinkQueries
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.producers.suggested_orders.RetailerPosOnHand
import com.faire.persistence.Transactor
import com.faire.pos.RetailerPosProductOptionInventoryQueries
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads the session retailer's current POS on-hand for the product from Layout's POS replicas.
 *
 * Reads Layout's own inventory and match replicas rather than calling shop-integration. An option's
 * on-hand is emitted only when the retailer has an active LINKED link, the option has a LINKED match
 * on that link, and the replicated inventoryCount is non-null.
 */
@Singleton
internal class RetailerPosOnHandProducer @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        sessionData: SessionData,
    ): RetailerPosOnHand? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null

        if (!settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727)) return null

        return transactor.callReplicaReadOnly { session ->
            val (posType, retailerPosLinkToken) = RetailerPosLinkQueries.findLinkedPosTypeAndLinkToken(
                session = session,
                retailerToken = retailerSessionData.retailerToken,
            ) ?: return@callReplicaReadOnly null

            val onHandByProductOptionToken = RetailerPosProductOptionInventoryQueries.findOnHandByProductOptionToken(
                session = session,
                retailerToken = retailerSessionData.retailerToken,
                retailerPosLinkToken = retailerPosLinkToken,
                productToken = productToken,
            )
            if (onHandByProductOptionToken.isEmpty()) return@callReplicaReadOnly null

            RetailerPosOnHand(
                posType = posType,
                onHandByProductOptionToken = onHandByProductOptionToken,
            )
        }
    }
}
