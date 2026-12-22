package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.enrichment.products.producers.BrowseContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.brand_page.BrandPageInStockLeadTimeTextResolver
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.SearchBrandsCatNavRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutCompilerContextRenderingConfigContextProducer @Inject internal constructor(
    private val brandPageInStockLeadTimeTextResolver: BrandPageInStockLeadTimeTextResolver,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): RenderingConfigContext? {
        val brandPageRequest = context.typedRequest<GetBrandPageSDUIFilteredComponentsRequest>()
        if (brandPageRequest != null) return brandPageRenderingConfigContext(context, brandPageRequest)
        val productGridRequest = context.typedRequest<ProductFirstCatNavRequest>()
        if (productGridRequest != null) {
            return browseRenderingConfigContext(
                context = context,
                pathIdentifier = productGridRequest.category,
                filterKeys = productGridRequest.filterKeys,
            )
        }
        val brandGridRequest = context.typedRequest<SearchBrandsCatNavRequest>()
        if (brandGridRequest != null) {
            return browseRenderingConfigContext(
                context = context,
                pathIdentifier = brandGridRequest.navigationPathIdentifier,
                filterKeys = brandGridRequest.filterKeys,
            )
        }
        val categoryPageRequest = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        return browseRenderingConfigContext(
            context = context,
            pathIdentifier = categoryPageRequest.pathIdentifier,
            filterKeys = categoryPageRequest.filterKeys,
        )
    }

    private fun browseRenderingConfigContext(
        context: LayoutCompilerContext,
        pathIdentifier: String?,
        filterKeys: List<String>,
    ): RenderingConfigContext? {
        if (pathIdentifier == null) return null
        return RenderingConfigContext(
            browseContext = BrowseContext(
                pathIdentifier = pathIdentifier,
                filterKeys = filterKeys,
                isBrandFirstCategory = context.navigationTree
                    .findCategoryByPathIdentifier(pathIdentifier)
                    ?.isProductBased != true,
            ),
        )
    }

    private fun brandPageRenderingConfigContext(
        context: LayoutCompilerContext,
        request: GetBrandPageSDUIFilteredComponentsRequest,
    ): RenderingConfigContext? {
        val brandToken = context.identifier?.toToken<BRAND>() ?: return null
        val inStockLeadTimeTextProvider = brandPageInStockLeadTimeTextResolver.resolve(request.filterKeys, brandToken)
            ?: return null
        return RenderingConfigContext(inStockLeadTimeTextProvider = inStockLeadTimeTextProvider)
    }
}
