package com.faire.reorder_hub.producers

import com.faire.layout.SDUISectionFactory
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutComponents
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class TileLayoutComponentsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        pageTemplateData: PageTemplateSelector.PageTemplateData,
        tileComponents: List<Component>,
        flowLayoutSpacing: ReorderHubFlowLayoutSpacing,
    ): LayoutComponents? {
        if (tileComponents.isEmpty()) return null

        return LayoutComponents(
            components = tileComponents,
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = pageTemplateData.template.getFPSLayoutConfig(
                    aboveFilterBarLayoutComponents = null,
                    components = tileComponents,
                ).layoutConfig,
                rowSpacing = flowLayoutSpacing.rowSpacing,
                columnSpacing = flowLayoutSpacing.columnSpacing,
            ),
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class TileLayoutComponents
