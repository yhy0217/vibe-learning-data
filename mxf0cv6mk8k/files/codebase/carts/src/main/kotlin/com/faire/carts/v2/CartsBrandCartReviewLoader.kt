package com.faire.carts.v2

import com.faire.carts.persistence.DbBrandCartReviewEventTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCartV2
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_WARNING_THRESHOLD = 100
private val logger = Logger.getLogger(ProductArea.DATABASE)

@Singleton
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CartsBrandCartReviewLoader @Inject constructor(
    private val transactor: Transactor,
) : BrandCartReviewLoader {
    // Loads the most recent review for each given brand cart
    override fun loadMostRecentBrandCartReviews(
        brandCartTokens: List<Token<BRAND_CART>>,
    ): Map<Token<BRAND_CART>, BrandCartV2.BrandCartReview> {
        if (brandCartTokens.size > IN_CLAUSE_WARNING_THRESHOLD) {
            logger.warn("Large number of tokens for IN clause")
        }

        return transactor.callPrimaryReadOnly { session ->
            brandCartTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE) { tokensChunk ->
                session.createYawnProjectedCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
                    val brandCarts = join(reviewEvents.brandCart)
                    val users = join(reviewEvents.user)
                    addIn(brandCarts.token, tokensChunk)
                    addIsNull(reviewEvents.cancelledAt)
                    project(
                        BrandCartReviewLoader_ReviewForBrandCartProjection.create(
                            brandCartToken = YawnProjections.groupBy(brandCarts.token),
                            requestedByFirstName = YawnProjections.groupBy(users.firstName),
                            createdAt = YawnProjections.max(reviewEvents.createdAt),
                        ),
                    )
                }.list().sortedBy { it.createdAt }
            }
                .flatten()
                .associateBy(
                    keySelector = { it.brandCartToken },
                    valueTransform = { review ->
                        BrandCartV2.BrandCartReview(
                            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
                            requestedBy = review.requestedByFirstName,
                        )
                    },
                )
        }
    }
}
