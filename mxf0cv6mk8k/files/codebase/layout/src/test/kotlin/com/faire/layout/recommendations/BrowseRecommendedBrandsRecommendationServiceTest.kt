package com.faire.layout.recommendations

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER
import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.proto.data.LayoutElement
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseRecommendedBrandsRecommendationServiceTest {
    private val browseConfigFetcher: BrowseConfigFetcher = mockk()
    private val browseExperienceChecker: BrowseExperienceChecker = mockk()
    private val genericBrandTokenRecommenderFactory: GenericRecommender.Factory<Token<BRAND>> = mockk()
    private val layoutEntitiesProvider: LayoutEntitiesProvider = mockk()

    private val service = BrowseRecommendedBrandsRecommendationService(
        browseConfigFetcher = browseConfigFetcher,
        genericBrandTokenRecommenderFactory = genericBrandTokenRecommenderFactory,
        browseExperienceChecker = browseExperienceChecker,
        layoutEntitiesProvider = layoutEntitiesProvider,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val browseIdentifier = "home_living|decor"
    private val componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER

    @Test
    fun `resolveBrandTokens returns null when retailer is not found`() {
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns null

        val result = service.resolveBrandTokens(
            retailerToken = retailerToken,
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveBrandTokens returns null when recommendation fetch is empty`() {
        givenLayoutRetailer()
        every {
            browseConfigFetcher.getRecommendation(
                audience = any<RecommenderRetailer>(),
                browseIdentifier = browseIdentifier,
                componentIdentifier = componentIdentifier,
                genericRecommenderFactory = genericBrandTokenRecommenderFactory,
            )
        } returns listOf()

        val result = service.resolveBrandTokens(
            retailerToken = retailerToken,
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveBrandTokens returns ranked brand tokens`() {
        givenLayoutRetailer()
        val brandTokens = List(3) { Token.generate<BRAND>() }
        every {
            browseConfigFetcher.getRecommendation(
                audience = any<RecommenderRetailer>(),
                browseIdentifier = browseIdentifier,
                componentIdentifier = componentIdentifier,
                genericRecommenderFactory = genericBrandTokenRecommenderFactory,
            )
        } returns brandTokens

        val result = service.resolveBrandTokens(
            retailerToken = retailerToken,
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
        )

        assertThat(result).containsExactlyElementsOf(brandTokens)
    }

    @Test
    fun `resolveBrandTokens for context returns null when browse page is ineligible`() {
        val context = compilerContext()
        every { browseExperienceChecker.isEligible(context.navigationTree, browseIdentifier) } returns false

        assertThat(service.resolveBrandTokens(context)).isNull()
    }

    @Test
    fun `resolveBrandTokens for context returns ranked brand tokens`() {
        val context = compilerContext()
        val brandTokens = List(3) { Token.generate<BRAND>() }

        givenLayoutRetailer()
        every { browseExperienceChecker.isEligible(context.navigationTree, browseIdentifier) } returns true
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = retailerToken,
                browseIdentifier = browseIdentifier,
                componentIdentifier = componentIdentifier,
            )
        } returns mockk<ComponentConfiguration>()
        every {
            browseConfigFetcher.getRecommendation(
                audience = any<RecommenderRetailer>(),
                browseIdentifier = browseIdentifier,
                componentIdentifier = componentIdentifier,
                genericRecommenderFactory = genericBrandTokenRecommenderFactory,
            )
        } returns brandTokens

        assertThat(service.resolveBrandTokens(context)).containsExactlyElementsOf(brandTokens)
    }

    private fun givenLayoutRetailer() {
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns LayoutRetailer(
            token = retailerToken.id,
            countryCode = "USA",
        )
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val navigationTree = mockk<CategoryTree>()
        val token = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val navigationTree: CategoryTree = navigationTree
            override val retailerTokenOptional: Token<RETAILER>? = token
            override val sessionData: SessionData = mockk(relaxed = true)
        }.apply {
            setSecondaryIdentifier(browseIdentifier)
            setPlatform(LayoutElement.Platform.WEB)
        }
    }
}
