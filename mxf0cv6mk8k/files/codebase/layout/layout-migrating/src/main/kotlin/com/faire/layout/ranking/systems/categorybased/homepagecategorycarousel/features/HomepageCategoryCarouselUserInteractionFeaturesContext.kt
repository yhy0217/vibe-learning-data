package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.features

import com.faire.recommendations.activity.UserInteractionLog
import com.faire.search.ranking.systems.categorybased.common.userinteraction.CategoryBasedUserInteractionFeaturesContext
import com.faire.search.ranking.systems.categorybased.homepagecategorycarousel.features.HomepageCategoryCarouselFeaturesContext

class HomepageCategoryCarouselUserInteractionFeaturesContext(
    featuresContext: HomepageCategoryCarouselFeaturesContext,
    userInteractionLog: UserInteractionLog,
) : CategoryBasedUserInteractionFeaturesContext(
    featuresContext,
    userInteractionLog,
)
