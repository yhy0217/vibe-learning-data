package com.faire.fulfilled_by_faire

import com.faire.proto.data.CartItem

object FaireSourceLeadTimeService {
    fun cartItemHasFaireSourceLeadTime(
        isFaireSourceEligibleRetailer: Boolean,
        isFbfBenefitsBrand: Boolean,
        requestedShipDate: Long?,
        cartItem: CartItem,
    ): Boolean {
        return (
            isFaireSourceEligibleRetailer &&
                isFbfBenefitsBrand &&
                requestedShipDate == null && // Scheduled order, does not have Faire Source lead time
                cartItem.expectedShipDate == null // Preorder, does not have Faire Source lead time
            )
    }
}
