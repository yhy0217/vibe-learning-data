package com.faire.carts

import com.faire.carts.CartsCartManager.UpdatingUserToken
import com.faire.carts.persistence.DbCart
import com.faire.carts.producers.CartUpdateContext
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUpdateContextResolver @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
) {
    fun resolveUpdatingUserToken(isForBrandInvoice: Boolean): UpdatingUserToken {
        val sessionData = sessionDataProvider.get()
        if (sessionData != null) {
            return getUpdatingUserToken(sessionData)
        }
        if (isForBrandInvoice) {
            return UpdatingUserToken(
                userToken = null,
                isRetailer = false,
                bypassPreorderViewFilter = true,
                isRetailerInitiatedEdit = false,
            )
        }
        throw IllegalStateException("Attempted to get null session")
    }

    fun resolveContext(
        session: ReadSession,
        dbCart: DbCart,
        isForBrandInvoice: Boolean,
        updatingUserToken: UpdatingUserToken,
    ): CartUpdateContext {
        return CartUpdateContext(
            cartRetailer = dbCart.retailer?.toCartRetailer(),
            isForBrandInvoice = isForBrandInvoice,
            isForPurchaseOrder = dbCart.isForPurchaseOrder,
            bypassPreorderViewFilter = updatingUserToken.bypassPreorderViewFilter,
        )
    }

    private fun getUpdatingUserToken(sessionData: SessionData): UpdatingUserToken {
        return UpdatingUserToken(
            isRetailer = sessionData.isRetailer,
            userToken = sessionData.userToken,
            bypassPreorderViewFilter = false,
            isRetailerInitiatedEdit = sessionData.isRetailer,
        )
    }
}
