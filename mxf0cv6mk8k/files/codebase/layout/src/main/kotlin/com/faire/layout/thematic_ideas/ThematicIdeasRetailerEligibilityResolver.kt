package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Limits the thematic ideas hub, both generation and display, to retailers created on or after
 * [THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS].
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasRetailerEligibilityResolver @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
) {
    fun minRetailerCreatedAt(): DateTime = settings.get(THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS).toDateTime()

    fun isCreatedAtEligible(retailerCreatedAtMillis: Long?): Boolean =
        retailerCreatedAtMillis != null &&
            retailerCreatedAtMillis >= settings.get(THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS)

    fun filterEligible(retailerTokens: Collection<Token<RETAILER>>): Set<Token<RETAILER>> {
        val minCreatedAt = minRetailerCreatedAt()
        return retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            transactor.callReplicaReadOnly { session ->
                RetailerQueries.filterCreatedSince(session, chunk, minCreatedAt)
            }
        }
    }
}
