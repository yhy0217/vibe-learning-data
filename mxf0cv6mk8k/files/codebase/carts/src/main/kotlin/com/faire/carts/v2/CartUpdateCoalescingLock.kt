package com.faire.carts.v2

import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.carts.CartSetting.CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME
import com.faire.carts.CartSetting.CART_UPDATE_LOCK_DURATION_MS
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartUpdateCoalescingLock @Inject constructor(
    private val globalLock: GlobalLock,
    private val transactor: Transactor,
    private val settings: Settings,
) {
    fun <T> withLock(cartToken: Token<CART>, action: () -> T): T {
        check(!transactor.inTransaction()) {
            "CartUpdateCoalescingLock.withLock must not be called inside a transaction"
        }

        val lockName = "CartUpdateCoalescingLock:$cartToken"
        val lockDurationMillis = settings.get(CART_UPDATE_LOCK_DURATION_MS)
        val giveUpTimeMillis = settings.get(CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME)

        var actionStarted = false
        val runResult = try {
            globalLock.tryRunWithLock(
                lockName = lockName,
                lockDurationMillis = lockDurationMillis,
                giveUpTimeMillis = giveUpTimeMillis,
            ) {
                actionStarted = true
                action()
            }
        } catch (exception: Exception) {
            if (actionStarted) {
                throw exception
            }
            logger.warn(
                exception,
                "Cart update coalescing lock unavailable for cart $cartToken; executing update without lock",
            )
            return action()
        }

        return when (runResult) {
            is GlobalLock.RunResult.Executed -> runResult.result
            is GlobalLock.RunResult.CouldNotLock -> throw tooManyRequests()
        }
    }
}
