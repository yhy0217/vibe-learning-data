package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RECOMMENDATIONS_INFRASTRUCTURE
import com.faire.retailers.thematic_ideas.CompassRetailerThematicIdeasDynamoBackedDataProvider
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutThematicIdeasFetcherTest {
    private val compassRetailerThematicIdeasDynamoBackedDataProvider =
        mockk<CompassRetailerThematicIdeasDynamoBackedDataProvider>()

    private val fetcher = LayoutThematicIdeasFetcher(
        compassRetailerThematicIdeasDynamoBackedDataProvider = compassRetailerThematicIdeasDynamoBackedDataProvider,
    )

    @Test
    fun `getThematicIdeasForRetailer delegates to the Dynamo provider`() {
        val retailerToken = Token.generate<RETAILER>()
        val ideas = listOf(
            ThematicIdeaData(
                token = Token.generate(),
                retailerToken = retailerToken,
                name = "Candles",
                description = "Cozy candles",
                productTokens = listOf(),
                rank = 0,
            ),
        )
        every { compassRetailerThematicIdeasDynamoBackedDataProvider.get(retailerToken) } returns ideas

        assertThat(fetcher.getThematicIdeasForRetailer(retailerToken)).isEqualTo(ideas)
    }

    @Test
    fun `getThematicIdea delegates to the Dynamo provider`() {
        val retailerToken = Token.generate<RETAILER>()
        val ideaToken = Token.generate<THEMATIC_IDEA>()
        val idea = ThematicIdeaData(
            token = ideaToken,
            retailerToken = retailerToken,
            name = "Candles",
            description = "Cozy candles",
            productTokens = listOf(),
            rank = 0,
        )
        every { compassRetailerThematicIdeasDynamoBackedDataProvider.get(retailerToken, ideaToken) } returns idea

        assertThat(fetcher.getThematicIdea(retailerToken, ideaToken)).isEqualTo(idea)
    }

    @Test
    fun `getThematicIdea returns null when not found`() {
        val retailerToken = Token.generate<RETAILER>()
        val ideaToken = Token.generate<THEMATIC_IDEA>()
        every { compassRetailerThematicIdeasDynamoBackedDataProvider.get(retailerToken, ideaToken) } returns null

        assertThat(fetcher.getThematicIdea(retailerToken, ideaToken)).isNull()
    }
}
