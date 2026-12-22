package com.faire.layout.recommendations.sdui

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSetting.PDP_REC_SUBTITLES_261105
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val NO_SUBTITLE = RecommendationSubtitle(text = null, onView = listOf())

internal data class RecommendationSubtitle(
    val text: String?,
    val onView: List<Action>,
)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class RecommendationSubtitleResolver @Inject internal constructor(
    private val settings: Settings,
) {
    fun resolve(context: LayoutCompilerContext, text: () -> String?): RecommendationSubtitle {
        val retailerSession = RetailerSessionData.fromSessionData(context.sessionData) ?: return NO_SUBTITLE
        val copy = text() ?: return NO_SUBTITLE
        return RecommendationSubtitle(
            text = copy.takeIf { settings.get(retailerSession, PDP_REC_SUBTITLES_261105) },
            onView = listOf(Action(assignSetting = AssignSettingAction(settingName = PDP_REC_SUBTITLES_261105.name))),
        )
    }
}
