package com.faire.layout

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageLayoutCompiler
import com.faire.layout.category_page.CategoryPageLayoutCompiler
import com.faire.layout.discover_page.DiscoverPageLayoutCompiler
import com.faire.layout.faire_source_atc_mini_shop.FaireSourceAtcMiniShopLayoutCompiler
import com.faire.layout.homepage.logged_out.LoggedOutHomepageLayoutCompiler
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageLayoutCompiler
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypePageLayoutCompiler
import com.faire.layout.migrating.GlobalLayoutCalculatorJob
import com.faire.layout.pages.cart.CartPageLayoutCompiler
import com.faire.layout.product_page.ProductPageLayoutCompiler
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class GlobalLayoutCalculatorJobHandler @Inject constructor(
    private val discoverPageLayoutCompiler: DiscoverPageLayoutCompiler,
    private val brandPageLayoutCompiler: BrandPageLayoutCompiler,
    private val categoryPageLayoutCompiler: CategoryPageLayoutCompiler,
    private val productPageLayoutCompiler: ProductPageLayoutCompiler,
    private val faireSourceAtcMiniShopLayoutCompiler: FaireSourceAtcMiniShopLayoutCompiler,
    private val loggedOutHomepageLayoutCompiler: LoggedOutHomepageLayoutCompiler,
    private val loggedOutCategoryPageLayoutCompiler: LoggedOutCategoryPageLayoutCompiler,
    private val loggedOutStoreTypePageLayoutCompiler: LoggedOutStoreTypePageLayoutCompiler,
    private val cartPageLayoutCompiler: CartPageLayoutCompiler,
) : JobHandler<GlobalLayoutCalculatorJob> {
    override fun handle(job: GlobalLayoutCalculatorJob): JobRun {
        discoverPageLayoutCompiler.generateElements(GLOBAL)
        brandPageLayoutCompiler.generateElements(GLOBAL)
        categoryPageLayoutCompiler.generateElements(GLOBAL)
        productPageLayoutCompiler.generateElements(GLOBAL)
        faireSourceAtcMiniShopLayoutCompiler.generateElements(GLOBAL)
        loggedOutHomepageLayoutCompiler.generateElements(GLOBAL)
        loggedOutCategoryPageLayoutCompiler.generateElements(GLOBAL)
        loggedOutStoreTypePageLayoutCompiler.generateElements(GLOBAL)
        cartPageLayoutCompiler.generateElements(GLOBAL)

        return JobRun.done()
    }
}
