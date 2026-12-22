package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbListingQualityHeroImageSuggestion
import com.faire.carts.persistence.DbListingQualityHeroImageSuggestionTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.REVERTED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.STALE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.or
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ListingQualityHeroImageSuggestionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbListingQualityHeroImageSuggestion,
        ListingQualityHeroImageSuggestionEvent,
        TokenAndVersion,
        >() {
    override fun toEntityKey(event: ListingQualityHeroImageSuggestionEvent): TokenAndVersion {
        return TokenAndVersion(event.productToken, event.modelVersion)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<TokenAndVersion>,
    ): Map<TokenAndVersion, DbListingQualityHeroImageSuggestion> {
        return getByTokenAndVersion(session, entityKeys)
            .associateBy { TokenAndVersion(it.productToken, it.modelVersion) }
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbListingQualityHeroImageSuggestion?,
        event: ListingQualityHeroImageSuggestionEvent,
    ): DbListingQualityHeroImageSuggestion? {
        return when (event.state) {
            ACTIVE -> super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event)
            APPLIED, STALE, REVERTED -> {
                if (dbExistingEntity != null) {
                    // The source entity is already APPLIED or STALE, so we delete it in the carts database.
                    session.delete(dbExistingEntity)
                }
                return null
            }
        }
    }

    private fun getByTokenAndVersion(
        session: ReadSession,
        tokenAndVersions: Collection<TokenAndVersion>,
    ): List<DbListingQualityHeroImageSuggestion> {
        return tokenAndVersions.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbListingQualityHeroImageSuggestionTable) { suggestions ->
                    add(
                        or(
                            *chunk.map { key ->
                                and(
                                    eq(suggestions.productToken, key.productToken),
                                    eq(suggestions.modelVersion, key.modelVersion),
                                )
                            }.toTypedArray(),
                        ),
                    )
                }.list()
            }
    }
}

internal data class TokenAndVersion(
    val productToken: Token<PRODUCT>,
    val modelVersion: HeroImageRecommendation.ModelVersion,
)
