package com.faire.layout.homepage

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUIHomepageBannerCarouselComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.HomepageBannerCarouselComponent
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer-graph node for the homepage banner carousel. Delegates data fetching to
 * [HomepageBannerDataResolver].
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class HomepageBannerProducerRecommender @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val homepageBannerDataResolver: HomepageBannerDataResolver,
) : ComponentProducerRecommender<BannerCarouselUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) { homepageBannerDataResolver.resolveBannerData(context) }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BannerCarouselUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        return listOf(
            SDUIHomepageBannerCarouselComponentFactory.buildComponent(
                items = data.items,
                componentName = OnClickEventNames.HOMEPAGE_BANNER_CAROUSEL,
                isMobileApp = isMobileApp,
            ),
        )
    }
}

data class BannerCarouselUpdatedData(
    override val recommenderClassName: String? = null,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    val items: List<HomepageBannerCarouselComponent.HomepageBannerItem>,
) : RecommenderData
