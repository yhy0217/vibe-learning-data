package com.faire.layout.category_page.grid

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutSetting.SDUI_BROWSE_DATA_LOGGING_PARALLELIZE
import com.faire.layout.category_page.ForCatNavInteractionRecorder
import com.faire.search.ProductCatNavApiInteractionRecorder
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageCatNavInteractionRecorder @Inject constructor(
    private val productCatNavApiInteractionRecorder: ProductCatNavApiInteractionRecorder,
    private val settings: Settings,
    @ForCatNavInteractionRecorder private val executor: ExecutorService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun record(
        categoryPathIdentifier: String,
        pageNumber: Long,
        filterKeys: List<String>,
        productTokenToBrandToken: Map<String, String> = mapOf(),
        promotedProductIndices: List<Int> = listOf(),
    ) {
        if (actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true) return

        productCatNavApiInteractionRecorder.recordInteractions(
            categoryPathIdentifier = categoryPathIdentifier,
            pageNumber = pageNumber,
            filterKeys = filterKeys,
            productTokenToBrandToken = productTokenToBrandToken,
            promotedProductsIndices = promotedProductIndices,
            productTokens = productTokenToBrandToken.keys.toList(),
            parallelExecutor = if (settings.get(SDUI_BROWSE_DATA_LOGGING_PARALLELIZE)) executor else null,
        )
    }
}
