package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbLayoutListingQualityHeroImageSuggestion
import com.faire.layout.persistence.DbLayoutListingQualityHeroImageSuggestionTable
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

private const val IN_CLAUSE_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ListingQualityHeroImageSuggestionEventConsumer @Inject constructor(
    private val productImageVersionBumper: ProductImageVersionBumper,
) :
    BatchReplicatedEntityEventConsumer<
        DbLayoutListingQualityHeroImageSuggestion,
        ListingQualityHeroImageSuggestionEvent,
        TokenAndVersion,
        >() {
    override fun toEntityKey(event: ListingQualityHeroImageSuggestionEvent): TokenAndVersion {
        return TokenAndVersion(event.productToken, event.modelVersion)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<TokenAndVersion>,
    ): Map<TokenAndVersion, DbLayoutListingQualityHeroImageSuggestion> {
        return getByTokenAndVersion(session, entityKeys)
            .associateBy { TokenAndVersion(it.productToken, it.modelVersion) }
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbLayoutListingQualityHeroImageSuggestion?,
        event: ListingQualityHeroImageSuggestionEvent,
    ): DbLayoutListingQualityHeroImageSuggestion? {
        return when (event.state) {
            ACTIVE -> {
                val dbProductToBump = productImageVersionBumper.findProductWithPendingImageChange(
                    session = session,
                    productToken = event.productToken,
                    image = event.suggestedImage,
                )

                val dbSuggestion = super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event)
                if (dbSuggestion != null && dbProductToBump != null) {
                    productImageVersionBumper.bumpVersion(session, dbProductToBump)
                }

                dbSuggestion
            }
            APPLIED, STALE, REVERTED -> {
                // Delete the entity if it exists - these states indicate the suggestion is no longer active
                dbExistingEntity?.let { session.delete(it) }
                null
            }
        }
    }

    private fun getByTokenAndVersion(
        session: ReadSession,
        tokenAndVersions: Collection<TokenAndVersion>,
    ): List<DbLayoutListingQualityHeroImageSuggestion> {
        return tokenAndVersions.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbLayoutListingQualityHeroImageSuggestionTable) { suggestions ->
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
