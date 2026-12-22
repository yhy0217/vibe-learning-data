package com.faire.carts.producers

import com.faire.carts.CartSetting.FS_CART_MULTI_USER_SUPPORT_261201
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartReviewService
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class FaireSourceCartReviewState(
    val reviewInfo: BrandCartV2.BrandCartReview?,
    val multiUserSupportEnabled: Boolean,
)

@Singleton
internal class FaireSourceCartReviewStateProducer @Inject constructor(
    private val cartReviewService: CartReviewService,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) : Producer {
    @Produces
    fun produce(cartRetailer: CartRetailer): FaireSourceCartReviewState {
        val multiUserSupportEnabled = RetailerSessionData.fromSessionData(sessionDataProvider.get())?.let {
            settings.get(it, FS_CART_MULTI_USER_SUPPORT_261201)
        } ?: false
        return FaireSourceCartReviewState(
            reviewInfo = if (multiUserSupportEnabled) {
                cartReviewService.getReviewInfo(cartRetailer.cartToken)
            } else {
                null
            },
            multiUserSupportEnabled = multiUserSupportEnabled,
        )
    }
}
