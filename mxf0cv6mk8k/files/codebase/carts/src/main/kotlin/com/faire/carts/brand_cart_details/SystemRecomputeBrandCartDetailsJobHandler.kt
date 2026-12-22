package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class SystemRecomputeBrandCartDetailsJobHandler @Inject constructor() :
    RecomputeBrandCartDetailsJobHandler<SystemRecomputeBrandCartDetailsJob>(SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS)
