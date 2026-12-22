package com.faire.layout.browse_landing_page.retailer_layout_recommenders

import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.category.navigation.NavigationLinkConstants.FAIRE_SOURCE_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.browse_landing_page.BrowseTabTopGridBrandUpdatesBadgeResolver
import com.faire.layout.browse_landing_page.BrowseTabTopGridInsightImageResolver
import com.faire.proto.data.Image
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabTopGridInsightProducersTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val brandUpdatesImage = Image(url = "https://cdn.test/brand-updates.png")
    private val faireSourceImage = Image(url = "https://cdn.test/faire-source.png")

    private val imageResolver = mockk<BrowseTabTopGridInsightImageResolver> {
        every { brandUpdatesImage(retailerToken) } returns brandUpdatesImage
        every { faireSourceImage(retailerToken) } returns faireSourceImage
    }
    private val badgeResolver = mockk<BrowseTabTopGridBrandUpdatesBadgeResolver> {
        every { badgeText(retailerToken) } returns "5+"
    }

    private val brandUpdatesImageProducer = BrowseTabTopGridBrandUpdatesImageProducer(imageResolver)
    private val brandUpdatesBadgeProducer = BrowseTabTopGridBrandUpdatesBadgeProducer(badgeResolver)
    private val faireSourceImageProducer = BrowseTabTopGridFaireSourceImageProducer(imageResolver)

    @Test
    fun `each insight is fetched when its tile renders and insights are produced in the graph`() {
        val entries = Result.success(
            entries(BRAND_UPDATES_IDENTIFIER, FAIRE_SOURCE_IDENTIFIER, areInsightsProducedInGraph = true),
        )

        assertThat(brandUpdatesImageProducer.produces(entries)).isEqualTo(brandUpdatesImage)
        assertThat(brandUpdatesBadgeProducer.produces(entries)).isEqualTo("5+")
        assertThat(faireSourceImageProducer.produces(entries)).isEqualTo(faireSourceImage)
    }

    @Test
    fun `nothing is fetched when the recommender fetches insights itself`() {
        val entries = Result.success(
            entries(BRAND_UPDATES_IDENTIFIER, FAIRE_SOURCE_IDENTIFIER, areInsightsProducedInGraph = false),
        )

        assertThatNothingIsFetched(entries)
    }

    @Test
    fun `nothing is fetched for a tile the top grid does not render`() {
        val entries = Result.success(entries("bestsellers", areInsightsProducedInGraph = true))

        assertThatNothingIsFetched(entries)
    }

    @Test
    fun `only the rendered tile's insights are fetched`() {
        val entries = Result.success(entries(FAIRE_SOURCE_IDENTIFIER, areInsightsProducedInGraph = true))

        assertThat(brandUpdatesImageProducer.produces(entries)).isNull()
        assertThat(brandUpdatesBadgeProducer.produces(entries)).isNull()
        assertThat(faireSourceImageProducer.produces(entries)).isEqualTo(faireSourceImage)
    }

    @Test
    fun `nothing is fetched when the top grid has no entries or they failed upstream`() {
        assertThatNothingIsFetched(Result.success(null))
        assertThatNothingIsFetched(Result.failure(IllegalStateException("navigation unavailable")))
    }

    private fun assertThatNothingIsFetched(entries: Result<BrowseTabTopGridEntries?>) {
        assertThat(brandUpdatesImageProducer.produces(entries)).isNull()
        assertThat(brandUpdatesBadgeProducer.produces(entries)).isNull()
        assertThat(faireSourceImageProducer.produces(entries)).isNull()
    }

    private fun entries(
        vararg renderedTileIdentifiers: String,
        areInsightsProducedInGraph: Boolean,
    ): BrowseTabTopGridEntries = BrowseTabTopGridEntries(
        retailerToken = retailerToken,
        tiles = renderedTileIdentifiers.map { identifier ->
            BrowseTabTopGridTileData(
                identifier = identifier,
                displayText = identifier,
                image = Image(url = "https://cdn.test/default.png"),
                url = "/$identifier",
            )
        },
        areInsightsProducedInGraph = areInsightsProducedInGraph,
    )
}
