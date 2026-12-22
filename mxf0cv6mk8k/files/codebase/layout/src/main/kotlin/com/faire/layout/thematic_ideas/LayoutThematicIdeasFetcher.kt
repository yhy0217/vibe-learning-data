package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.retailers.thematic_ideas.CompassRetailerThematicIdeasDynamoBackedDataProvider
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class LayoutThematicIdeasFetcher @Inject constructor(
    private val compassRetailerThematicIdeasDynamoBackedDataProvider: CompassRetailerThematicIdeasDynamoBackedDataProvider,
) {
    fun getThematicIdeasForRetailer(retailerToken: Token<RETAILER>): List<ThematicIdeaData> {
        return compassRetailerThematicIdeasDynamoBackedDataProvider.get(retailerToken)
    }

    fun markShown(ideas: Collection<ThematicIdeaData>, now: Instant) {
        compassRetailerThematicIdeasDynamoBackedDataProvider.markShown(ideas, now)
    }

    fun getThematicIdea(retailerToken: Token<RETAILER>, ideaToken: Token<THEMATIC_IDEA>): ThematicIdeaData? {
        return compassRetailerThematicIdeasDynamoBackedDataProvider.get(retailerToken, ideaToken)
    }
}
