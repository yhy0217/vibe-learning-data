package com.faire.layout.retailers

import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN

object LayoutMilestones {
    val ALLOWED_MILESTONES = setOf(
        UserMilestone.RetailerMilestone.DISMISS_BRAND_SEARCH_ALERT,
        UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
        UserMilestone.RetailerMilestone.INSIDER_THRESHOLD_BADGE_TOOLTIP_SEEN,
        UserMilestone.RetailerMilestone.PRODUCT_TILE_IMAGE_CAROUSEL_HINT_APP_SEEN_COUNT,
        UserMilestone.RetailerMilestone.PRODUCT_TILE_IMAGE_CAROUSEL_HINT_WEB_SEEN_COUNT,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_DISMISS,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_SEEN,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_LOW_ENGAGED_DISMISS,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_LOW_ENGAGED_SEEN,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_DISMISS,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_SEEN,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_LOW_ENGAGED_DISMISS,
        UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_LOW_ENGAGED_SEEN,
    )
}
