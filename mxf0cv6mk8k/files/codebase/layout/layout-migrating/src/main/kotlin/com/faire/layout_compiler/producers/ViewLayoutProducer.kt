package com.faire.layout_compiler.producers

import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.PageComponentStyleApplier
import com.faire.layout_compiler.events.LayoutImpressionsRecorder
import com.faire.layout_compiler.page_template.SourceComponentMap
import com.faire.layout_compiler.page_template.TemplateSectionRenderer
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class ViewLayoutProducer @Inject internal constructor(
    private val layoutImpressionsRecorder: LayoutImpressionsRecorder,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        recommenderComponents: RecommenderComponents,
    ): ViewLayout {
        val compiler = context.layoutCompiler!!
        val pageTemplate = compiler.getPageTemplate(context)
        val requestId = context.requestId!!

        val decoratedComponents = recommenderComponents.componentsByRecommenderClass
            .mapValues { (recommenderClass, components) ->
                if (components.isEmpty()) {
                    components
                } else {
                    compiler.decorateRecommenderComponents(context, recommenderClass, components)
                }
            }
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = decoratedComponents,
            sources = pageTemplate.config.sources,
        )
        val renderedLayout = TemplateSectionRenderer.render(
            sections = pageTemplate.sectionsBuilder(sourceComponentMap),
            components = sourceComponentMap,
            displayPageType = compiler.getDisplayPageType(),
            viewInstanceIdentifier = compiler.getViewInstanceIdentifier(context),
            containerIdentifier = compiler.getContainerIdentifier(context),
            requestId = requestId,
        )
        if (renderedLayout.content.isEmpty()) {
            return ViewLayout()
        }
        val viewLayout = PageComponentStyleApplier.apply(renderedLayout, compiler)
        layoutImpressionsRecorder.recordImpression(
            displayPage = context.displayPage.toComponentDisplayPage(),
            components = viewLayout.renderedComponents(),
            categoryPageIdentifier = context.secondaryIdentifier,
            request = context.request,
            requestId = requestId,
            impressionPagination = compiler.getImpressionPagination(context),
            basePath = compiler.getImpressionBasePath(context),
            postSlottingCandidateSetIdByImpressionId = recommenderComponents.postSlottingCandidateSetIdByImpressionId,
            productImpressionBadgesByImpressionId = recommenderComponents.productImpressionBadgesByImpressionId,
            cachedRequestId = context.catalogCachedRequestId,
            cachedRequestIdByImpressionId = recommenderComponents.cachedRequestIdByImpressionId,
        )
        return viewLayout
    }
}
