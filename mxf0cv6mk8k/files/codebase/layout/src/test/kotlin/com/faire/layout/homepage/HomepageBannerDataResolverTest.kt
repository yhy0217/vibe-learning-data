package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.conductor.InternalConductorClient
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.e2e.EndToEndTesting
import com.faire.internal_service.GetConductorComponentsBySurfaceRequest
import com.faire.internal_service.GetConductorComponentsBySurfaceResponse
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.proto.conductor.FeatureName
import com.faire.proto.data.ConductorComponent
import com.faire.proto.data.ConductorSurface
import com.faire.proto.data.HomepageBannerCarouselComponent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomepageBannerDataResolverTest {
    private val internalConductorClient = mockk<InternalConductorClient>()

    private val retailerToken = Token.generate<RETAILER>()
    private val userToken = Token.generate<USER>()

    private fun resolver(env: Env = FakeEnv(Env.TEST), endToEndTesting: EndToEndTesting? = null): HomepageBannerDataResolver =
        HomepageBannerDataResolver(
            internalConductorClient = internalConductorClient,
            endToEndTesting = endToEndTesting,
            env = env,
        )

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val contextRetailerToken = retailerToken
        val contextUserToken = userToken
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns contextRetailerToken
        every { session.userToken } returns contextUserToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }
    }

    @Test
    fun `resolveBannerData returns null when retailer token is missing`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        every { session.userToken } returns userToken
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = null
        }

        val result = resolver().resolveBannerData(context)

        assertThat(result).isNull()
    }

    @Test
    fun `resolveBannerData drops carousel when fewer than 2 conductor items`() {
        every { internalConductorClient.getComponentsBySurface(any()) } returns oneItemCarouselResponse()

        val result = resolver().resolveBannerData(compilerContext())

        assertThat(result).isNull()
    }

    @Test
    fun `resolveBannerData sends the expected surface and limit to conductor`() {
        val request = mutableListOf<GetConductorComponentsBySurfaceRequest>()
        every { internalConductorClient.getComponentsBySurface(capture(request)) } returns twoItemCarouselResponse()

        resolver().resolveBannerData(compilerContext())

        assertThat(request.single().surface).isEqualTo(ConductorSurface.HOMEPAGE_BANNER_CAROUSEL)
        assertThat(request.single().limit).isEqualTo(20)
        assertThat(request.single().retailerToken).isEqualTo(retailerToken.id)
        assertThat(request.single().userToken).isEqualTo(userToken.id)
    }

    @Test
    fun `resolveBannerData collects items from conductor when enough are returned`() {
        every { internalConductorClient.getComponentsBySurface(any()) } returns twoItemCarouselResponse()

        val result = resolver().resolveBannerData(compilerContext())

        assertThat(result).isNotNull()
        assertThat(result!!.onClickEventName).isEqualTo(OnClickEventNames.HOMEPAGE_BANNER_CAROUSEL)
        assertThat(result.items.map { it.title }).containsExactly("Default Banner 1", "Default Banner 2")
    }

    @Test
    fun `resolveBannerData falls back to mock items in the sandbox environment when conductor returns no components`() {
        every {
            internalConductorClient.getComponentsBySurface(any())
        } returns GetConductorComponentsBySurfaceResponse(components = listOf())

        val result = resolver(env = FakeEnv(Env.SANDBOX)).resolveBannerData(compilerContext())

        assertThat(result).isNotNull()
        assertThat(result!!.items).isNotEmpty()
    }

    @Test
    fun `resolveBannerData returns null when conductor returns no components outside e2e and sandbox`() {
        every {
            internalConductorClient.getComponentsBySurface(any())
        } returns GetConductorComponentsBySurfaceResponse(components = listOf())

        val result = resolver().resolveBannerData(compilerContext())

        assertThat(result).isNull()
    }

    private fun buildConductorComponent(
        item: HomepageBannerCarouselComponent.HomepageBannerItem,
        featureName: FeatureName = FeatureName.FIRST_ORDER_INCENTIVE,
    ): ConductorComponent {
        return ConductorComponent(
            featureName = featureName,
            homepageBannerItem = item,
        )
    }

    private fun twoItemCarouselResponse(): GetConductorComponentsBySurfaceResponse = GetConductorComponentsBySurfaceResponse(
        components = listOf(
            buildConductorComponent(
                HomepageBannerCarouselComponent.HomepageBannerItem(
                    title = "Default Banner 1",
                    buttonLabel = "Shop",
                    imageUrl = "https://cdn.faire.com/default1-square.png",
                    wideImageUrl = "https://cdn.faire.com/default1-16x9.png",
                ),
            ),
            buildConductorComponent(
                HomepageBannerCarouselComponent.HomepageBannerItem(
                    title = "Default Banner 2",
                    buttonLabel = "Browse",
                    imageUrl = "https://cdn.faire.com/default2-square.png",
                    wideImageUrl = "https://cdn.faire.com/default2-16x9.png",
                ),
            ),
        ),
    )

    private fun oneItemCarouselResponse(): GetConductorComponentsBySurfaceResponse = GetConductorComponentsBySurfaceResponse(
        components = listOf(
            buildConductorComponent(
                HomepageBannerCarouselComponent.HomepageBannerItem(
                    title = "Single Banner",
                    buttonLabel = "Click",
                    imageUrl = "https://cdn.faire.com/single-square.png",
                    wideImageUrl = "https://cdn.faire.com/single-16x9.png",
                ),
            ),
        ),
    )
}
