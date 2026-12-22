package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/**
 * Represents a text content sync field with its configuration and operations. Declared at the top
 * level (rather than nested in [FieldLevelNonImageContentSyncComponentTest]) so JUnit's parameterized
 * test discovery can resolve it as a `@MethodSource` parameter type.
 */
internal sealed class ProductContentFieldConfig(
    val fieldName: String,
    val expectedUpdateMaskPath: String,
) {
    abstract fun enableField(test: FieldLevelNonImageContentSyncComponentTest)
    abstract fun disableField(test: FieldLevelNonImageContentSyncComponentTest)
    abstract fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet

    override fun toString(): String = fieldName

    object Name : ProductContentFieldConfig("name", "name") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushNames = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushNames = false, pushDescriptions = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            return MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProduct::name,
                    oldValue = "Old Name",
                    newValue = "New Name",
                )
            }
        }
    }

    object Description : ProductContentFieldConfig("description", "description") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushDescriptions = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushDescriptions = false, pushNames = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            return MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProduct::description,
                    oldValue = "Old Description",
                    newValue = "New Description",
                )
            }
        }
    }

    object Sku : ProductContentFieldConfig("SKU", "brandCode") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushSku = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushSku = false, pushNames = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            val optionChangeSet = MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProductOption::sku,
                    oldValue = "OLD-SKU",
                    newValue = "NEW-SKU",
                )
            }
            return MutableChangeSet().apply {
                this += PropertyChange.Collection(
                    DbPosProduct::options,
                    MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                        updated = mapOf(test.getFirstOptionId() to optionChangeSet),
                    ),
                )
            }
        }
    }

    object Upc : ProductContentFieldConfig("UPC", "gtin") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushUpc = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushUpc = false, pushNames = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            val optionChangeSet = MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProductOption::upc,
                    oldValue = "111111111111",
                    newValue = "222222222222",
                )
            }
            return MutableChangeSet().apply {
                this += PropertyChange.Collection(
                    DbPosProduct::options,
                    MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                        updated = mapOf(test.getFirstOptionId() to optionChangeSet),
                    ),
                )
            }
        }
    }

    object HarmonizedSystemCode : ProductContentFieldConfig("harmonized system code", "tariffCode") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushHarmonizedSystemCode = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushHarmonizedSystemCode = false, pushNames = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            val optionChangeSet = MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProductOption::harmonized_system_code,
                    oldValue = "1234.56",
                    newValue = "7890.12",
                )
            }
            return MutableChangeSet().apply {
                this += PropertyChange.Collection(
                    DbPosProduct::options,
                    MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                        updated = mapOf(test.getFirstOptionId() to optionChangeSet),
                    ),
                )
            }
        }
    }

    object Weight : ProductContentFieldConfig("weight", "measurements") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushWeight = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushWeight = false, pushNames = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            val optionChangeSet = MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProductOption::mass,
                    oldValue = 1.0,
                    newValue = 2.5,
                )
            }
            return MutableChangeSet().apply {
                this += PropertyChange.Collection(
                    DbPosProduct::options,
                    MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                        updated = mapOf(test.getFirstOptionId() to optionChangeSet),
                    ),
                )
            }
        }
    }

    object CountryOfOrigin : ProductContentFieldConfig("countryOfOrigin", "madeInCountry") {
        override fun enableField(test: FieldLevelNonImageContentSyncComponentTest) {
            test.brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = true)
        }

        override fun disableField(test: FieldLevelNonImageContentSyncComponentTest) {
            // Disable only this field, enable at least one other field so that content sync is still enabled
            test.brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = false, pushNames = true)
        }

        override fun createChangeSet(test: FieldLevelNonImageContentSyncComponentTest): MutableChangeSet {
            val optionChangeSet = MutableChangeSet().apply {
                this += PropertyChange.Scalar(
                    DbPosProductOption::countryOfOrigin,
                    oldValue = "US",
                    newValue = "CA",
                )
            }
            return MutableChangeSet().apply {
                this += PropertyChange.Collection(
                    DbPosProduct::options,
                    MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                        updated = mapOf(test.getFirstOptionId() to optionChangeSet),
                    ),
                )
            }
        }
    }
}

/**
 * Tests that verify field-level text content sync controls work correctly, by calling
 * [FaireProductContentChangedJobHandler] directly. This ensures that only enabled text fields
 * (name, description, SKU, UPC, etc.) are synced when content changes occur.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FieldLevelNonImageContentSyncComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireProductContentChangedJobHandler: FaireProductContentChangedJobHandler

    internal lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        brandsPosTester.runShopifyProductPullTasks()

        posProductId = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!.id
        }
    }

    @Test
    fun `skip job when pushAllContent is true but no fields are enabled`() {
        // Disable all content sync fields
        brandsPosTester.enableContentSyncFields(
            pushNames = false,
            pushDescriptions = false,
            pushSku = false,
            pushUpc = false,
            pushHarmonizedSystemCode = false,
            pushWeight = false,
            pushCountryOfOrigin = false,
        )

        val changeSet = MutableChangeSet()
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet, pushAllContent = true))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Brand does not have product content sync enabled.")
        }
    }

    @ParameterizedTest(name = "skip job when {0} is disabled and does not change")
    @MethodSource("textFields")
    fun `skip job when field is disabled and does not change`(fieldConfig: ProductContentFieldConfig) {
        fieldConfig.disableField(this)

        val changeSet = MutableChangeSet()
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("No product content changes detected.")
        }
    }

    @ParameterizedTest(name = "skip job when {0} is disabled but changes")
    @MethodSource("textFields")
    fun `skip job when field is disabled and changes`(fieldConfig: ProductContentFieldConfig) {
        fieldConfig.disableField(this)

        val changeSet = fieldConfig.createChangeSet(this)
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("No product content changes detected.")
        }
    }

    @ParameterizedTest(name = "skip job when {0} is enabled but does not change")
    @MethodSource("textFields")
    fun `skip job when field is enabled but does not change`(fieldConfig: ProductContentFieldConfig) {
        fieldConfig.enableField(this)

        val changeSet = MutableChangeSet()
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("No product content changes detected.")
        }
    }

    @ParameterizedTest(name = "sync only {0} when enabled and changes")
    @MethodSource("textFields")
    fun `sync only field when enabled and changes`(fieldConfig: ProductContentFieldConfig) {
        fieldConfig.enableField(this)

        val changeSet = fieldConfig.createChangeSet(this)
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify only this field was updated in the request
        val updateRequest = takeLastUpdateProductRequest()
        when (fieldConfig) {
            is ProductContentFieldConfig.Name,
            is ProductContentFieldConfig.Description,
            is ProductContentFieldConfig.CountryOfOrigin,
            -> {
                // Product-level fields
                assertThat(updateRequest.product?.updateMask?.paths).containsExactly(fieldConfig.expectedUpdateMaskPath)
            }
            is ProductContentFieldConfig.Sku,
            is ProductContentFieldConfig.Upc,
            is ProductContentFieldConfig.HarmonizedSystemCode,
            is ProductContentFieldConfig.Weight,
            -> {
                // Option-level fields
                assertThat(updateRequest.product?.options).hasSize(1)
                assertThat(updateRequest.product?.options?.single()?.updateMask?.paths)
                    .containsExactly(fieldConfig.expectedUpdateMaskPath)
            }
        }
    }

    @Test
    fun `sync multiple option fields when multiple enabled and some change`() {
        // Enable option-level fields
        brandsPosTester.enableContentSyncFields(
            pushSku = true,
            pushUpc = true,
            pushWeight = true,
            pushHarmonizedSystemCode = true,
            pushCountryOfOrigin = true,
        )

        // Do not change harmonized system code to verify only changed fields are synced
        val newSku = "NEW-SKU-123"
        val newUpc = "123456789012"
        val newWeight = 2.5
        val optionChangeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProductOption::sku,
                oldValue = "OLD-SKU",
                newValue = newSku,
            )
            this += PropertyChange.Scalar(
                DbPosProductOption::upc,
                oldValue = "111111111111",
                newValue = newUpc,
            )
            this += PropertyChange.Scalar(
                DbPosProductOption::mass,
                oldValue = 1.0,
                newValue = newWeight,
            )
        }

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(updated = mapOf(getFirstOptionId() to optionChangeSet)),
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify all option fields were updated
        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product?.options).hasSize(1)
        val optionUpdateMask = updateRequest.product?.options?.single()?.updateMask?.paths
        assertThat(optionUpdateMask).containsExactlyInAnyOrder("brandCode", "gtin", "measurements")
        assertThat(optionUpdateMask).doesNotContain("tariffCode")
        val productUpdateMask = updateRequest.product?.updateMask?.paths
        assertThat(productUpdateMask).doesNotContain("madeInCountry")
    }

    @Test
    fun `sync all enabled fields when pushAllContent is true regardless of changeSet`() {
        // Enable only names and sku, description and UPC are disabled
        brandsPosTester.enableContentSyncFields(
            pushNames = true,
            pushDescriptions = false,
            pushSku = true,
            pushUpc = false,
        )

        // Empty changeSet but pushAllContent = true
        val changeSet = MutableChangeSet()
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet, pushAllContent = true))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify that the job synced the enabled fields
        val updateRequest = takeLastUpdateProductRequest()
        // Description is disabled, so it should not be in the update mask
        assertThat(updateRequest.product?.updateMask?.paths).doesNotContain("description")
        assertThat(updateRequest.product?.updateMask?.paths).contains("name")
        assertThat(updateRequest.product?.name).isEqualTo("Product Title 123")
        assertThat(updateRequest.product?.options).hasSize(1)
        val optionUpdateMask = updateRequest.product?.options?.single()?.updateMask?.paths
        assertThat(optionUpdateMask).contains("brandCode")
        // UPC (gtin) is disabled, so it should not be in the update mask
        assertThat(optionUpdateMask).doesNotContain("gtin")
    }

    @Test
    fun `countryOfOrigin still syncs end to end after COO feature flags are removed`() {
        brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = true)

        val changeSet = ProductContentFieldConfig.CountryOfOrigin.createChangeSet(this)
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product?.updateMask?.paths).containsExactly("madeInCountry")
    }

    @Test
    fun `pushAllContent scoped to country of origin updates madeInCountry without options mask`() {
        brandsPosTester.enableContentSyncFields(
            pushNames = false,
            pushDescriptions = false,
            pushSku = false,
            pushUpc = false,
            pushHarmonizedSystemCode = false,
            pushWeight = false,
            pushCountryOfOrigin = true,
        )

        val jobRun = faireProductContentChangedJobHandler.handle(
            buildJob(MutableChangeSet(), pushAllContent = true).copy(
                fields = setOf(ContentSyncField.COUNTRY_OF_ORIGIN),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product?.updateMask?.paths).containsExactly("madeInCountry")
        assertThat(updateRequest.product?.options).isEmpty()
    }

    @Test
    fun `sync only product level fields when pushAllContent is true but no option level fields enabled`() {
        // Enable only product-level fields, disable all option-level fields
        brandsPosTester.enableContentSyncFields(
            pushNames = true,
            pushDescriptions = true,
            pushSku = false,
            pushUpc = false,
            pushHarmonizedSystemCode = false,
            pushWeight = false,
            pushCountryOfOrigin = false,
        )

        // Empty changeSet but pushAllContent = true
        val changeSet = MutableChangeSet()
        val jobRun = faireProductContentChangedJobHandler.handle(buildJob(changeSet, pushAllContent = true))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify only product-level fields were synced
        val updateRequest = takeLastUpdateProductRequest()
        val productUpdateMaskPaths = updateRequest.product?.updateMask?.paths
        assertThat(productUpdateMaskPaths).containsExactlyInAnyOrder("name", "description")
        assertThat(productUpdateMaskPaths).doesNotContain("options")
        assertThat(updateRequest.product?.name).isEqualTo("Product Title 123")
        assertThat(updateRequest.product?.description).isEqualTo("Description")

        // Options should be empty since no option-level fields are enabled
        assertThat(updateRequest.product?.options).isEmpty()
    }

    private fun takeLastUpdateProductRequest(): UpdateProductRequest {
        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(requests).isNotEmpty()
        return requests.last()
    }

    private fun buildJob(
        changeSet: MutableChangeSet,
        pushAllContent: Boolean = false,
    ): FaireProductContentChangedJob {
        return FaireProductContentChangedJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = changeSet,
            pushAllContent = pushAllContent,
        )
    }

    internal fun getFirstOptionId(): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.options.first().id
        }
    }

    companion object {
        @JvmStatic
        fun textFields(): Stream<Arguments> {
            return Stream.of(
                Arguments.of(ProductContentFieldConfig.Name),
                Arguments.of(ProductContentFieldConfig.Description),
                Arguments.of(ProductContentFieldConfig.Sku),
                Arguments.of(ProductContentFieldConfig.Upc),
                Arguments.of(ProductContentFieldConfig.HarmonizedSystemCode),
                Arguments.of(ProductContentFieldConfig.Weight),
                Arguments.of(ProductContentFieldConfig.CountryOfOrigin),
            )
        }
    }
}
