package com.faire.carts.persistence

import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.yawn.project.YawnProjection
import org.hibernate.sql.JoinType

internal object ListingQualityRecommendationQueries {
    fun getAllByEntityKeys(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>>,
    ): List<DbProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbProductListingQualityRecommendationTable) { listingQualityRecommendation ->
            addIn(listingQualityRecommendation.token, entityKeys)
        }.list()
    }

    fun getAppliedByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<RecommendationsData> {
        val listingQualityRecommendationRequiredData = session
            .createYawnProjectedCriteria(DbProductListingQualityRecommendationTable) { recommendations ->
                val titleRecommendations = join(recommendations.titleRecommendations, JoinType.LEFT_OUTER_JOIN)
                val descriptionRecommendations = join(recommendations.descriptionRecommendations, JoinType.LEFT_OUTER_JOIN)
                val heroImageRecommendations = join(recommendations.heroImageRecommendations, JoinType.LEFT_OUTER_JOIN)
                addEq(recommendations.state, ProductListingQualityRecommendationState.APPLIED)
                addIn(recommendations.productToken, productTokens)

                project(
                    ListingQualityRecommendationQueries_ListingQualityRecommendationRequiredDataProjection.create(
                        productToken = recommendations.productToken,
                        recommendationType = recommendations.recommendationType,
                        replacedTitle = titleRecommendations.replacedTitle,
                        replacedDescription = descriptionRecommendations.replacedDescription,
                        modelVersion = titleRecommendations.modelVersion,
                        replacedImageToken = heroImageRecommendations.replacedImageToken,
                    ),
                )
            }.list()

        val imagesByToken = listingQualityRecommendationRequiredData
            .asSequence()
            .mapNotNull { it.replacedImageToken }
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                ImageQueries.findByTokensWithTags(session, chunk)
            }
            .associateBy { it.token }

        return listingQualityRecommendationRequiredData.map { data ->
            RecommendationsData(
                productToken = data.productToken,
                recommendationType = data.recommendationType,
                replacedTitle = data.replacedTitle,
                replacedDescription = data.replacedDescription,
                modelVersion = data.modelVersion,
                replacedImage = data.replacedImageToken?.let { imagesByToken[it]?.toImage() },
            )
        }
    }

    @YawnProjection
    data class ListingQualityRecommendationRequiredData(
        val productToken: Token<PRODUCT>,
        val recommendationType: ProductListingQualityRecommendation.Type,
        val replacedTitle: String? = null,
        val replacedDescription: String? = null,
        val modelVersion: ModelVersion? = null,
        val replacedImageToken: Token<IMAGE>? = null,
    )

    data class RecommendationsData(
        val productToken: Token<PRODUCT>,
        val recommendationType: ProductListingQualityRecommendation.Type,
        val replacedTitle: String? = null,
        val replacedDescription: String? = null,
        val modelVersion: ModelVersion? = null,
        val replacedImage: Image? = null,
    )
}
