package com.faire.shop_integration.syncpos.shopify.selling_plan

import java.time.Duration
import kotlin.random.Random

private const val MIN_DEFERRAL_DELAY_SECONDS = 30L
private const val MAX_DEFERRAL_DELAY_SECONDS = 60L
private const val MAX_DEFERRALS = 10

internal object ShopifySellingPlanChangeDeferralActionResolver {
    sealed interface DeferralAction {
        data class Defer(val nextDeferralCount: Int, val delay: Duration) : DeferralAction

        data object GiveUp : DeferralAction
    }

    fun resolve(deferralCount: Int, random: Random = Random.Default): DeferralAction {
        if (deferralCount >= MAX_DEFERRALS) return DeferralAction.GiveUp
        return DeferralAction.Defer(
            nextDeferralCount = deferralCount + 1,
            delay = Duration.ofSeconds(random.nextLong(MIN_DEFERRAL_DELAY_SECONDS, MAX_DEFERRAL_DELAY_SECONDS + 1)),
        )
    }
}
