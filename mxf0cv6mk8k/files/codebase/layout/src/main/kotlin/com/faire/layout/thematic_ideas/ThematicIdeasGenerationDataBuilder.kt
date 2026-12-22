package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesDynamoBackedDataProvider
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesV2DynamoBackedDataProvider
import com.faire.retailers.profile.RetailerProfile
import com.faire.retailers.profile.RetailerProfileFetcher
import com.faire.retailers.profile.RetailerProfileResolver
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasGenerationDataBuilder @Inject constructor(
    private val preSignUpActivitiesDynamoBackedDataProvider: PreSignUpActivitiesDynamoBackedDataProvider,
    private val preSignUpActivitiesV2DynamoBackedDataProvider: PreSignUpActivitiesV2DynamoBackedDataProvider,
    private val retailerProfileFetcher: RetailerProfileFetcher,
    private val streamingSignalsFetcher: ThematicIdeasStreamingSignalsFetcher,
    private val recentOrdersFetcher: ThematicIdeasRecentOrdersFetcher,
) {
    fun build(
        retailerTokens: Set<Token<RETAILER>>,
        openingSoonTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, ThematicIdeasGenerationData> {
        val v1Activities = preSignUpActivitiesDynamoBackedDataProvider.getPreSignUpActivities(retailerTokens)
        val v2Activities = preSignUpActivitiesV2DynamoBackedDataProvider.getPreSignupActivitiesV2(retailerTokens)
        val profiles = retailerProfileFetcher.get(retailerTokens)
        val streamingSignals = streamingSignalsFetcher.fetch(retailerTokens)
        val recentOrderedProductTokens = recentOrdersFetcher.fetch(retailerTokens)

        return retailerTokens.associateWith { retailerToken ->
            val profile = profiles[retailerToken]
            val streaming = streamingSignals[retailerToken]
            val orderedProductTokens = recentOrderedProductTokens[retailerToken].orEmpty()
            val seenProductTokens = orderedProductTokens.toMutableSet()
            val cartedProductTokens = takeUnused(
                streaming?.cartedProductTokens.orEmpty(),
                PRODUCT_TOKEN_FILL_TARGET - orderedProductTokens.size,
                seenProductTokens,
            )
            val clickedProductTokens = takeUnused(
                streaming?.clickedProductTokens.orEmpty(),
                PRODUCT_TOKEN_FILL_TARGET - orderedProductTokens.size - cartedProductTokens.size,
                seenProductTokens,
            )
            val googleStoreType = profile?.let { RetailerProfileResolver.bestGoogleStoreType(it) }
            ThematicIdeasGenerationData(
                preSignUpActivities = v1Activities[retailerToken] ?: listOf(),
                preSignUpActivitiesV2 = v2Activities[retailerToken] ?: listOf(),
                signupStoreDescription = profile?.signupStoreDescription,
                styleQuizStoreType = profile?.styleQuizStoreType.takeIf { googleStoreType == null },
                googleStoreType = googleStoreType,
                openingDate = profile?.takeIf { retailerToken in openingSoonTokens }?.openingDateMillis(),
                country = profile?.basedInCountry,
                isSignupGeneration = false,
                clickedProductTokens = clickedProductTokens,
                recentSearchQueries = streaming?.searchQueries.orEmpty(),
                recentCartedProductTokens = cartedProductTokens,
                recentOrderedProductTokens = orderedProductTokens,
            )
        }
    }

    private fun takeUnused(
        source: List<String>,
        remaining: Int,
        seenProductTokens: MutableSet<String>,
    ): List<String> {
        if (remaining <= 0) return listOf()
        return source.asSequence()
            .filter { token -> token.isNotEmpty() && seenProductTokens.add(token) }
            .take(remaining)
            .toList()
    }

    private fun RetailerProfile.openingDateMillis(): Long? {
        val year = openingYear ?: return null
        val month = openingMonth ?: return null
        return startOfMonth(year = year, monthOfYear = month).millis
    }

    private fun startOfMonth(year: Int, monthOfYear: Int): DateTime {
        return DateTime(year, monthOfYear, 1, 0, 0)
    }

    internal companion object {
        const val OPENING_SOON_SIGNUP_WINDOW_MONTHS = 4
        const val PRODUCT_TOKEN_FILL_TARGET = 4
    }
}
