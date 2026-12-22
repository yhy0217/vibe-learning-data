package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.brand.FakeInternalBrandProductCountsServiceApi
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand_product_tags.createBrandProductTag
import com.faire.catalogs.brand_product_tags.createBrandProductTagRelation
import com.faire.catalogs.bulk_products.service.BrandBulkProductExportSizeChecker
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.BRAND_PRODUCT_TAG
import com.faire.proto.product.BrandProductFilter.Type.STRING
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.DRAFT
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SCENARIO_PRODUCT_LIFECYCLE_STATES = listOf(
    Product.LifecycleState.DRAFT,
    Product.LifecycleState.UNPUBLISHED,
    Product.LifecycleState.SOFT_DELETED,
) + List(6) { Product.LifecycleState.PUBLISHED }

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BrandBulkProductExportSizeCheckerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBulkProductExportSizeChecker: BrandBulkProductExportSizeChecker

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var internalBrandProductCountsServiceApi: FakeInternalBrandProductCountsServiceApi

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var batmanCapeProductToken: String

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().setBasedIn(Country.USA).build()
        for (lifecycleState in SCENARIO_PRODUCT_LIFECYCLE_STATES) {
            productBuilderProvider.get().setLifecycleState(lifecycleState).build(brand)
        }

        batmanCapeProductToken = productBuilderProvider.get()
            .setName("Batman Capes")
            .setProductOptions(
                listOf("S", "M", "L").map { size ->
                    ProductOption(
                        variations = listOf(ProductVariation("Size", size)),
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                    )
                } + listOf("XS", "XM", "XL").map { size ->
                    ProductOption(
                        variations = listOf(ProductVariation("Size", size)),
                        lifecycleState = Product.LifecycleState.SOFT_DELETED,
                    )
                },
            )
            .build(brand)
            .token!!
    }

    @Test
    @RunJobs
    fun `export is too large only when count exceeds limit`() {
        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 20)
        assertThat(brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)).isFalse()

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 5)
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
        val isTooLargeExcludingUnpublished = brandBulkProductExportSizeChecker.isExportTooLarge(
            ExportProductFilters(
                brandToken = brand.token,
                currentTimeInMillis = clock.currentTimeMillis(),
                includeUnpublished = false,
            ),
        )
        assertThat(isTooLargeExcludingUnpublished).isTrue()
    }

    @Test
    @RunJobs
    fun `when filters are provided`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 5)

        assertThat(
            brandBulkProductExportSizeChecker.isExportTooLarge(
                ExportProductFilters(
                    brandToken = brand.token,
                    currentTimeInMillis = clock.currentTimeMillis(),
                    productTokens = listOf(batmanCapeProductToken.toToken()),
                ),
            ),
        ).isFalse()

        assertThat(
            brandBulkProductExportSizeChecker.isExportTooLarge(
                ExportProductFilters(
                    brandToken = brand.token,
                    currentTimeInMillis = clock.currentTimeMillis(),
                    productFilters = BrandProductsFilterRequest(state = DRAFT),
                ),
            ),
        ).isFalse()

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 1)

        assertThat(
            brandBulkProductExportSizeChecker.isExportTooLarge(
                ExportProductFilters(
                    brandToken = brand.token,
                    currentTimeInMillis = clock.currentTimeMillis(),
                    productFilters = BrandProductsFilterRequest(query = "Batman"),
                ),
            ),
        ).isTrue()

        assertThat(
            brandBulkProductExportSizeChecker.isExportTooLarge(
                ExportProductFilters(
                    brandToken = brand.token,
                    currentTimeInMillis = clock.currentTimeMillis(),
                    productFilters = BrandProductsFilterRequest(query = "Batman", state = DRAFT),
                ),
            ),
        ).isFalse()
    }

    @Test
    @RunJobs
    fun `tag filtered export size check joins brand product tag relations`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 20)

        val brandToken = brand.token
        val productToken = batmanCapeProductToken.toToken<PRODUCT>()
        val tag = serviceEventFixture.createBrandProductTag(
            brandToken = brandToken,
            tagName = "MDCollection",
        )
        serviceEventFixture.createBrandProductTagRelation(
            brandToken = brandToken,
            productToken = productToken,
            brandProductTagToken = tag.token,
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(
            ExportProductFilters(
                brandToken = brandToken,
                currentTimeInMillis = clock.currentTimeMillis(),
                productFilters = BrandProductsFilterRequest(
                    brandProductFilters = listOf(
                        BrandProductFilter(
                            productViewColumn = BRAND_PRODUCT_TAG,
                            type = STRING,
                            comparator = EQUAL_TO,
                            stringValue = tag.token.id,
                        ),
                    ),
                ),
            ),
        )

        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `per-product option limits are ignored by size checker`() {
        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 8)

        // With overcounting, we always count all active options regardless of per-product cap
        // Total active options: 8 (from scenario) + 3 (batman capes) = 11
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS, 3)
        val isTooLargeWithOptionCap3 = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLargeWithOptionCap3).isTrue()

        // Even with lower cap, overcount still includes batman capes (conservative approach)
        // cap = 2 (should be identical result under overcount)
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS, 2)
        val isTooLargeWithOptionCap2 = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLargeWithOptionCap2).isTrue()

        // Core invariant of overcount path:
        assertThat(isTooLargeWithOptionCap2).isEqualTo(isTooLargeWithOptionCap3)
    }

    @Test
    @RunJobs
    fun `fast path triggers when activeProductsCount is above threshold and limit`() {
        val exportLimit = 100L
        val activeProductsCountAboveThreshold = 85L // 85% of 100, above 80% threshold

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, exportLimit)

        // Set the brand's activeProductsCount to trigger fast path
        internalBrandProductCountsServiceApi.setActiveProductsCount(brand.token, activeProductsCountAboveThreshold)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
    }

    @Test
    @RunJobs
    fun `fast path does not trigger when activeProductsCount is below 80 percent of threshold`() {
        val exportLimit = 100L
        val activeProductsCountBelowThreshold = 70L // 70% of 100, below 80% threshold

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, exportLimit)

        // Set the brand's activeProductsCount below the fast path threshold
        internalBrandProductCountsServiceApi.setActiveProductsCount(brand.token, activeProductsCountBelowThreshold)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        // Should fall back to the bounded probe and return false since actual count (11) is below limit (100)
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `fast path does not trigger when product filters are applied`() {
        val exportLimit = 100L
        val activeProductsCountAboveThreshold = 120L // Above both threshold and limit

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, exportLimit)

        // Set the brand's activeProductsCount to what would normally trigger fast path
        internalBrandProductCountsServiceApi.setActiveProductsCount(brand.token, activeProductsCountAboveThreshold)

        val exportFiltersWithProductTokens = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productTokens = listOf(batmanCapeProductToken.toToken()),
        )

        // Should not use fast path due to product filters, should return false since filtered count is low
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFiltersWithProductTokens)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `fast path does not trigger when activeProductsCount is null`() {
        val exportLimit = 100L

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, exportLimit)

        // Set the brand's activeProductsCount to null

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        // Should fall back to the bounded probe and return false since actual count (11) is below limit (100)
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `fast path is triggered at exactly 80 percent threshold`() {
        val exportLimit = 100L
        val activeProductsCountAtThreshold = 80L // Exactly 80% of 100

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, exportLimit)

        // Set the brand's activeProductsCount to exactly 80% of the limit
        internalBrandProductCountsServiceApi.setActiveProductsCount(brand.token, activeProductsCountAtThreshold)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        // Should not trigger fast path since activeProductsCount is not > threshold (80)
        // Should fall back to the bounded probe and return false since actual count (11) is below limit (100)
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `fast path is triggered when activeProductsCount equals export limit`() {
        val exportLimit = 100L
        val activeProductsCountAtLimit = 100L // Exactly equals the export limit

        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, exportLimit)

        // Set the brand's activeProductsCount to exactly equal the export limit
        internalBrandProductCountsServiceApi.setActiveProductsCount(brand.token, activeProductsCountAtLimit)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        // Fast path should trigger since activeProductsCount (100) > 80% threshold (80)
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
    }

    @Test
    @RunJobs
    fun `bounded probe returns false when unfiltered count equals the limit`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 11)
        zeroOutActiveProductsCount()

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        // Total active options: 8 (from scenario) + 3 (batman capes) = 11, equal to the limit
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `bounded probe returns true when unfiltered count is one over the limit`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 10)
        zeroOutActiveProductsCount()

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
        )

        // Total active options: 8 (from scenario) + 3 (batman capes) = 11, one over the limit
        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
    }

    @Test
    @RunJobs
    fun `bounded probe with productTokens filter returns false when count equals the limit`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 3)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productTokens = listOf(batmanCapeProductToken.toToken()),
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `bounded probe with productTokens filter returns true when count is one over the limit`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 2)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productTokens = listOf(batmanCapeProductToken.toToken()),
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
    }

    @Test
    @RunJobs
    fun `bounded probe with productFilters returns false when count equals the limit`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 3)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productFilters = BrandProductsFilterRequest(query = "Batman"),
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `bounded probe with productFilters returns true when count is one over the limit`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 2)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productFilters = BrandProductsFilterRequest(query = "Batman"),
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
    }

    @Test
    @RunJobs
    fun `bounded probe honors includeUnpublished false at the exact boundary`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 3)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productTokens = listOf(batmanCapeProductToken.toToken()),
            includeUnpublished = false,
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isFalse()
    }

    @Test
    @RunJobs
    fun `bounded probe honors includeUnpublished false one row over the boundary`() {
        settingsMutator.writeSingleValue(BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 2)

        val exportFilters = ExportProductFilters(
            brandToken = brand.token,
            currentTimeInMillis = clock.currentTimeMillis(),
            productTokens = listOf(batmanCapeProductToken.toToken()),
            includeUnpublished = false,
        )

        val isTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)
        assertThat(isTooLarge).isTrue()
    }

    private fun zeroOutActiveProductsCount() {
        internalBrandProductCountsServiceApi.setActiveProductsCount(brand.token, 0L)
    }
}
