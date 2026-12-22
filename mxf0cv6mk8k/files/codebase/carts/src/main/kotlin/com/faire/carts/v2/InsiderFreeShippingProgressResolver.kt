package com.faire.carts.v2

import com.faire.core.money.coerceAtLeast
import com.faire.core.money.isZero
import com.faire.core.money.minus
import com.faire.proto.data.FaireMoney

internal sealed interface InsiderFreeShippingProgress {
    data object Unlocked : InsiderFreeShippingProgress

    data object StaticThreshold : InsiderFreeShippingProgress

    data class Countdown(val remaining: FaireMoney) : InsiderFreeShippingProgress
}

internal object InsiderFreeShippingProgressResolver {
    fun resolve(
        threshold: FaireMoney,
        orderTotal: FaireMoney,
        appliesThreshold: Boolean,
        isUnlockedWithoutThreshold: Boolean,
        showStaticThreshold: Boolean,
    ): InsiderFreeShippingProgress {
        val remaining = (threshold - orderTotal).coerceAtLeast(0)
        return when {
            isUnlockedWithoutThreshold -> InsiderFreeShippingProgress.Unlocked
            showStaticThreshold && appliesThreshold -> InsiderFreeShippingProgress.StaticThreshold
            appliesThreshold && remaining.isZero() -> InsiderFreeShippingProgress.Unlocked
            else -> InsiderFreeShippingProgress.Countdown(remaining)
        }
    }
}
