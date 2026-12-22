// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.BrazeBackInStockSubscribedData
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class BackInStockSubscribedBrazeEventParameters(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
) : BrazeEventParameters

@Singleton
@TagProductArea(ProductArea.BRAZE)
internal class BackInStockSubscribedBrazeEventSender @Inject internal constructor() :
    BrazeEventSender<BackInStockSubscribedBrazeEventParameters>(),
    BackInStockSubscribedNotifier {
    override fun compile(
        eventParameters: BackInStockSubscribedBrazeEventParameters,
    ): BrazeCompilationResult {
        return BrazeCompilationResult.Success(
            BrazeEventProperties(
                brazeBackInStockSubscribedData = BrazeBackInStockSubscribedData(
                    productToken = eventParameters.productToken.id,
                    productOptionToken = eventParameters.productOptionToken?.id,
                ),
            ),
        )
    }

    override fun notifySubscribed(
        userToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    ) {
        compileAndSendForRetailer(
            retailerToken = retailerToken,
            eventParameters = BackInStockSubscribedBrazeEventParameters(
                productToken = productToken,
                productOptionToken = productOptionToken,
            ),
            overrideRecipientUserToken = userToken,
        )
    }
}
