package com.faire.layout.product_page

import com.faire.api.requireRequestNotNull
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.min

@Singleton
internal class ProductPageSduiPageFetcher @Inject constructor(
    private val productPageLayoutCompiler: ProductPageLayoutCompiler,
    private val settings: Settings,
) {
    fun getSDUIPage(request: ProductPageLayoutRequest): ViewLayout {
        val productToken = requireRequestNotNull(request.productToken) {
            "Must include a product token in the request"
        }
        if (request.isSDUI == false) return ViewLayout()

        val defaultElementDataLimit = settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val elementDataLimit = request.layoutElementsDataLimit?.let { min(it, defaultElementDataLimit) }
            ?: defaultElementDataLimit

        return productPageLayoutCompiler.getSDUIPage(
            request = request,
            identifier = productToken,
            defaultContainerTileLimit = elementDataLimit,
        )
    }
}
