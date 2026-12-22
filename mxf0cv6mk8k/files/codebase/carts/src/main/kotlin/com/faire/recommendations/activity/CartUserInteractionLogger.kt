package com.faire.recommendations.activity

import com.faire.core.time.Clock
import com.faire.proto.data.CartInteraction
import com.faire.proto.data.UserInteraction
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUserInteractionLogger @Inject constructor(
    private val clock: Clock,
    private val userInteractionLogger: UserInteractionLogger,
) {
    fun recordCartInteraction(cartToken: String) {
        val interaction = CartInteraction(
            cartToken = cartToken,
        )

        userInteractionLogger.writeUserInteraction(
            UserInteraction(
                interactionTime = clock.currentTimeMillis(),
                cartInteraction = interaction,
            ),
        )
    }
}
