package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.features

import com.faire.recommendations.activity.UserInteractionLog
import com.faire.search.ranking.systems.brandbased.common.userinteraction.BrandBasedUserInteractionFeaturesContext

/**
 * BrandBasedUserInteraction feature context for HomepageBrandCarousel
 */
class HomepageBrandCarouselUserInteractionFeaturesContext(
    homepageBrandCarouselFeaturesContext: HomepageBrandCarouselFeaturesContext,
    userInteractionLog: UserInteractionLog,
) : BrandBasedUserInteractionFeaturesContext(
    homepageBrandCarouselFeaturesContext,
    userInteractionLog,
)
