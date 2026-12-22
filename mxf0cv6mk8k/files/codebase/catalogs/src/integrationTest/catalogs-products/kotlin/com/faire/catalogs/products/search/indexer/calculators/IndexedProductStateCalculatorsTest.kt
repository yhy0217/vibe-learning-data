package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.BESTSELLER
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.CORE_DATA
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.DORMANT_STATUS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.INVENTORY_UNITS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.LISTING_QUALITY_ISSUES
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.LISTING_QUALITY_RECOMMENDATIONS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.PRODUCT_TAGS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.WEB_BRIDGE
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductBestsellerCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCoreDataCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductDormantStatusCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductInventoryQuantityCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductListingQualityIssuesStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductListingQualityRecommendationsStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductTagsStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductWebBridgeCalculator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductStateCalculatorsTest {
    @MiskTestModule
    private val module = TestCatalogsRealElasticsearchModule

    @Inject
    private lateinit var stateCalculators: Map<CalculatorScope, IndexedProductStateCalculator>

    @Test
    fun `bindings from UpdateScope to calculator are correct`() {
        assertThat(stateCalculators[CORE_DATA]).isInstanceOf(IndexedProductCoreDataCalculator::class.java)
        assertThat(stateCalculators[PRODUCT_TAGS]).isInstanceOf(IndexedProductTagsStateCalculator::class.java)
        assertThat(stateCalculators[INVENTORY_UNITS]).isInstanceOf(IndexedProductInventoryQuantityCalculator::class.java)
        assertThat(stateCalculators[LISTING_QUALITY_ISSUES])
            .isInstanceOf(IndexedProductListingQualityIssuesStateCalculator::class.java)
        assertThat(stateCalculators[LISTING_QUALITY_RECOMMENDATIONS])
            .isInstanceOf(IndexedProductListingQualityRecommendationsStateCalculator::class.java)
        assertThat(stateCalculators[WEB_BRIDGE]).isInstanceOf(IndexedProductWebBridgeCalculator::class.java)
        assertThat(stateCalculators[BESTSELLER]).isInstanceOf(IndexedProductBestsellerCalculator::class.java)
        assertThat(stateCalculators[DORMANT_STATUS]).isInstanceOf(IndexedProductDormantStatusCalculator::class.java)
    }

    @Test
    fun `every calculator scope has a bound calculator`() {
        assertThat(stateCalculators.keys).containsExactlyInAnyOrderElementsOf(CalculatorScope.entries)
    }
}
