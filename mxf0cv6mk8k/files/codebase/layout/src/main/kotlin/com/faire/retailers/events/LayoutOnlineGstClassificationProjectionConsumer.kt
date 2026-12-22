package com.faire.retailers.events

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_STYLE_QUIZ
import com.faire.retailers.LayoutOnlineGstClassificationDataProvider
import com.faire.retailers.NuxRetailerOnlineGstClassificationChangeEvent
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent.EventName.REMOVE
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(RETAILER_STYLE_QUIZ)

private const val RETAILER_TOKEN_COLUMN = "retailer_token"
private const val GOOGLE_STORE_TYPE_COLUMN = "google_store_type"

/**
 * Reacts to changes on `backend.nux_retailer_online_gst_classification_v2` for the layout service:
 *
 * 1. Projects them into the layout-local `layout.nux_retailer_online_gst_classification` table
 *    so the layout service can read its own GST classification source instead of the cross-service
 *    backend table.
 * 2. Invalidates the layout-bound [RetailerGoogleStoreTypeCache] for the affected retailers so any
 *    layout-side reader picks up the new value immediately. No layout code reads this cache today,
 *    but it's wired and any future reader would inherit the staleness silently — invalidating
 *    here keeps parity with the monolith and search consumers. Each service has its own
 *    [RetailerGoogleStoreTypeCache] instance backed by its own Redis, so the monolith's
 *    invalidation doesn't reach layout.
 *
 * Per event:
 *   - REMOVE → delete the local row, invalidate the cache.
 *   - INSERT / MODIFY with a non-null `google_store_type` in the new image → upsert the local row,
 *     invalidate the cache.
 *   - INSERT / MODIFY with a null `google_store_type` (NO_MAPPING outcome) → skip the projection
 *     write (the writer never flips a previously non-null value back to null, so there's no stale
 *     row to clean up), but still invalidate the cache: an earlier read may have cached `null` for
 *     this retailer and we want subsequent reads to re-fetch the now-existing source row.
 *
 * Malformed events (missing `retailer_token`) are logged and skipped so a bad event can't poison
 * the rest of the batch. Cache invalidation happens once per batch with all touched tokens to
 * keep this to a single Redis round-trip.
 */
@Singleton
@TagProductArea(RETAILER_STYLE_QUIZ)
internal class LayoutOnlineGstClassificationProjectionConsumer @Inject constructor(
    private val layoutOnlineGstClassificationDataProvider: LayoutOnlineGstClassificationDataProvider,
    private val retailerGoogleStoreTypeCache: RetailerGoogleStoreTypeCache,
) : BatchEventConsumer<NuxRetailerOnlineGstClassificationChangeEvent> {
    override fun consumeBatch(events: List<NuxRetailerOnlineGstClassificationChangeEvent>) {
        val affectedRetailerTokens = mutableSetOf<Token<RETAILER>>()
        for (event in events) {
            val retailerToken = consume(event) ?: continue
            affectedRetailerTokens.add(retailerToken)
        }
        if (affectedRetailerTokens.isNotEmpty()) {
            retailerGoogleStoreTypeCache.invalidateAll(affectedRetailerTokens)
        }
    }

    /** Returns the affected retailer token if the event was actionable, or `null` if it was skipped. */
    private fun consume(event: NuxRetailerOnlineGstClassificationChangeEvent): Token<RETAILER>? {
        val rawRetailerToken = event.dynamodb.keys[RETAILER_TOKEN_COLUMN]?.s
        if (rawRetailerToken == null) {
            logger.warn(
                message = "Missing $RETAILER_TOKEN_COLUMN in NuxRetailerOnlineGstClassificationChangeEvent",
                metadata = mapOf("event" to event.toString()),
            )
            return null
        }
        val retailerToken = rawRetailerToken.toToken<RETAILER>()

        if (event.eventName == REMOVE.name) {
            layoutOnlineGstClassificationDataProvider.delete(retailerToken)
            return retailerToken
        }

        val googleStoreType = event.dynamodb.newImage?.get(GOOGLE_STORE_TYPE_COLUMN)?.s
        if (googleStoreType != null) {
            layoutOnlineGstClassificationDataProvider.put(retailerToken, googleStoreType)
        }
        return retailerToken
    }
}
