package com.faire.layout.homepage

import com.faire.conductor.InternalConductorClient
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.e2e.EndToEndTesting
import com.faire.internal_service.GetConductorComponentsBySurfaceRequest
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.ConductorSurface
import com.faire.proto.data.HomepageBannerCarouselComponent
import com.faire.proto.data.ServerColor
import com.faire.proto.slate.foundations.Color
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)

private const val MAX_CONDUCTOR_COMPONENTS = 20
private const val MIN_CAROUSEL_BANNERS = 2

/**
 * Resolves homepage banner carousel data from Conductor for [HomepageBannerProducerRecommender].
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomepageBannerDataResolver @Inject constructor(
    private val internalConductorClient: InternalConductorClient,
    private val endToEndTesting: EndToEndTesting?,
    private val env: Env,
) {
    fun resolveBannerData(context: LayoutCompilerContext): BannerCarouselUpdatedData? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null

        val retailerToken = context.retailerTokenOptional ?: return null
        val userToken = retailerSessionData.userToken ?: return null

        var items = collectConductorBannerItems(retailerToken.id, userToken.id)
        if (items.isEmpty() && (endToEndTesting?.isAuthenticated() == true || env.isSandbox)) {
            items = getMockBannerItemsForE2E()
        }
        if (items.isEmpty()) return null

        return BannerCarouselUpdatedData(
            onClickEventName = OnClickEventNames.HOMEPAGE_BANNER_CAROUSEL,
            items = items,
        )
    }

    private fun collectConductorBannerItems(
        retailerTokenId: String,
        userTokenId: String,
    ): List<HomepageBannerCarouselComponent.HomepageBannerItem> {
        val response = internalConductorClient.getComponentsBySurface(
            GetConductorComponentsBySurfaceRequest(
                retailerToken = retailerTokenId,
                userToken = userTokenId,
                surface = ConductorSurface.HOMEPAGE_BANNER_CAROUSEL,
                limit = MAX_CONDUCTOR_COMPONENTS,
            ),
        )

        if (response.components.isEmpty()) {
            return listOf()
        }

        val names = response.components.mapNotNull { it.featureName?.name }.joinToString(", ")
        if (response.components.size < MIN_CAROUSEL_BANNERS) {
            logger.info("Conductor returned too few items for homepage banner carousel. Dropping: $names")
            return listOf()
        } else {
            logger.info("Conductor returned ${response.components.size} items for homepage banner carousel: $names")
        }

        return response.components.mapNotNull { it.homepageBannerItem }
    }

    private fun getMockBannerItemsForE2E(): List<HomepageBannerCarouselComponent.HomepageBannerItem> {
        return listOf(
            HomepageBannerCarouselComponent.HomepageBannerItem(
                title = "Everything you need this Father’s Day",
                buttonLabel = "Shop now",
                backgroundColor = ServerColor(slateColor = Color.EXPRESSIVE_SURFACE_OLIVE),
                imageUrl = "https://cdn.faire.com/fastly/0332e879475cfe1f25a56cd06b8accbffb72f28bda5b22e5884e6dd58be17346.jpeg",
                wideImageUrl = "https://cdn.faire.com/fastly/010582308b52c0565fc2711f6bc84ff9461aacc6614b7f1f38baa483cb56c7c7.jpeg",
            ),
            HomepageBannerCarouselComponent.HomepageBannerItem(
                title = "Buy on the go with the Faire app",
                buttonLabel = "Download app",
                backgroundColor = ServerColor(slateColor = Color.EXPRESSIVE_SURFACE_EARTH),
                imageUrl = "https://cdn.faire.com/fastly/16be1bfcb3d022d697d0b2796936d2302b1743581027a96f93885629adc6cf62.jpeg",
                wideImageUrl = "https://cdn.faire.com/fastly/4583b819994318443cf0ff1cb4ae8d1b26e07126994618e362917cc679953096.jpeg",
            ),
            HomepageBannerCarouselComponent.HomepageBannerItem(
                title = "Work together, all in one place",
                buttonLabel = "Invite team",
                backgroundColor = ServerColor(slateColor = Color.EXPRESSIVE_SURFACE_OLIVE),
                imageUrl = "https://cdn.faire.com/fastly/e4db16a63df2e15889938224aac34f303b47a081cbf1256fdfaf96cc68bc6545.jpeg",
                wideImageUrl = "https://cdn.faire.com/fastly/af089fd04e1889633db2759ea1f227a099e44e054fef5abc88442eabac9c659d.jpeg",
            ),
        )
    }
}
