package com.faire.layout.faire_pay

import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FairePaySetupCompleteLayoutRequest
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FairePaySetupCompleteLayoutCompiler @Inject internal constructor() :
    LayoutCompiler<FairePaySetupCompleteLayoutRequest>(
        displayPage = DisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE,
        displayPageType = DisplayPageType.SDUI_FAIRE_PAY_SETUP_COMPLETE_PAGE,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    ) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(FairePaySetupCompleteRecommenderSource) { recs, _ ->
            // recs.completeYourCart emits a single CarouselComponent (brand tiles scroll rather than
            // wrap); recs.ideasForYou emits a single GridComponent. Both are full-width components in
            // one vertical stack, so the two areas always occupy the same width regardless of how
            // many brands or products either one has - no per-tile width matching needed. An empty
            // completeYourCart source (fewer than the minimum eligible brands) simply contributes no
            // components here. rowSpacing is the only gap between these two components, so it's fixed
            // at a uniform 24px (Spacing.L) rather than a separate spacer component.
            stackSection(
                isRequiredForInteractivity = false,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.L),
            ) {
                componentGroup(recs.completeYourCart)
                componentGroup(recs.ideasForYou)
            }
        }
    }
}
