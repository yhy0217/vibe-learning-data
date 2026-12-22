package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.persistence.Id
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId

/**
 * One way of telling a brand that an entity resolution run has finished, such as an email or an in-app banner.
 *
 * [NotifyBrandOfEntityResolutionResultsJobHandler] is the only caller. It runs once a request reaches DONE, after
 * checking that the request is DONE, matching is enabled for the brand and the brand link is LINKED, and then calls
 * every nudge in turn with the same [EntityResolutionResults]. To add a nudge, implement this interface in its own
 * `@Singleton` and add it to the handler's list; existing nudges do not change.
 *
 * Each implementation must:
 * - Decide on its own whether it applies, from its own setting and the results, and return
 *   [EntityResolutionNudgeOutcome.Skipped] with a reason when it does not. The handler applies no per-nudge rules.
 * - Be idempotent per request, keyed on [EntityResolutionResults.requestToken], because the job can be redelivered
 *   and the handler calls every nudge again on each run.
 * - Not throw for an expected skip, such as a missing recipient, so one nudge never stops the ones after it.
 * - Run outside a transaction and open its own if it needs to read more data, because the handler calls it after its
 *   read-only transaction has closed.
 */
internal interface EntityResolutionResultsNudge {
    /** Names the nudge in the job run's message, which lists what was sent and what was skipped. */
    val nudgeName: String

    /** Sends the nudge for one finished request, or says why it was skipped. */
    fun send(results: EntityResolutionResults): EntityResolutionNudgeOutcome
}

internal sealed interface EntityResolutionNudgeOutcome {
    data object Sent : EntityResolutionNudgeOutcome

    data class Skipped(val reason: String) : EntityResolutionNudgeOutcome
}

internal data class EntityResolutionResults(
    val brandToken: Token<BRAND>,
    val brandLinkId: Id<DbBrandLink>,
    val requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    val shopifyStoreId: ShopifyStoreId,
    val linkedOptionCount: Int,
    val pendingOptionCount: Int,
    val importedOptionCount: Int,
)
