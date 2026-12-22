package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.persistence.toId
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_DATE_UPDATES_261215
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KProperty

private val POS_PRODUCT_ID = 456.toId<DbPosProduct>()
private val POS_PRODUCT_OPTION_ID = 123.toId<DbPosProductOption>()
private val OTHER_POS_PRODUCT_ID = 789.toId<DbPosProduct>()

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class BrandPreorderClassificationSyncEventListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var listener: BrandPreorderClassificationSyncEventListener

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        jobPublisher.runJobs(false)
    }

    @Test
    fun `publishes a preorder status refresh when the product title changes and title is selected`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        onPosProductUpdated(productChangeSet(DbPosProduct::name, oldValue = "Lamp", newValue = "Preorder Lamp"))

        with(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().single()) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductId).isEqualTo(POS_PRODUCT_ID)
        }
    }

    @Test
    fun `publishes a preorder status refresh when the product description changes and description is selected`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.DESCRIPTION))

        onPosProductUpdated(productChangeSet(DbPosProduct::description, oldValue = null, newValue = "Ships in March"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).hasSize(1)
    }

    @Test
    fun `publishes a preorder status refresh when a product tag is added and tags are selected`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TAGS))
        val tagsChangeSet = MutableCollectionChangeSet.create<String>()
        tagsChangeSet.trackAddedItem("preorder")

        onPosProductUpdated(tagsChangeSet.toChangeSet(DbPosProduct::tags_v2))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).hasSize(1)
    }

    @Test
    fun `publishes a preorder status refresh when a variant name changes and title is selected`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        onPosProductUpdated(optionChangeSet(DbPosProductOption::name, oldValue = "Red", newValue = "Pre-order Red"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).hasSize(1)
    }

    @Test
    fun `publishes a preorder status refresh when the theme template changes and theme template is selected`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.THEME_TEMPLATE))

        onPosProductUpdated(
            productChangeSet(DbShopifyPosProductTemplateSuffix::templateSuffix, oldValue = null, newValue = "preorder"),
        )

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).hasSize(1)
    }

    @Test
    fun `does not publish when the theme template changes, is not selected and preorder date updates are off`() {
        turnOffPreorderDateUpdates()
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TITLE))

        onPosProductUpdated(
            productChangeSet(DbShopifyPosProductTemplateSuffix::templateSuffix, oldValue = "preorder", newValue = null),
        )

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish when no preorder signal source changed`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        onPosProductUpdated(optionChangeSet(DbPosProductOption::sku, oldValue = "SKU-1", newValue = "SKU-2"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the changed field is not a selected source and preorder date updates are off`() {
        turnOffPreorderDateUpdates()
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TITLE))

        onPosProductUpdated(productChangeSet(DbPosProduct::description, oldValue = null, newValue = "Ships in March"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the matching source was soft-deleted`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TITLE))
        softDeleteSignalSources()

        onPosProductUpdated(productChangeSet(DbPosProduct::name, oldValue = "Lamp", newValue = "Preorder Lamp"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the brand syncs preorders as available to ship`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP)

        onPosProductUpdated(productChangeSet(DbPosProduct::name, oldValue = "Lamp", newValue = "Preorder Lamp"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        onPosProductUpdated(productChangeSet(DbPosProduct::name, oldValue = "Lamp", newValue = "Preorder Lamp"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `publishes a preorder status refresh per product when selling plans change and the preorder app is selected`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.PREORDER_APP))

        onSellingPlansUpdated(setOf(POS_PRODUCT_ID, OTHER_POS_PRODUCT_ID))

        val jobs = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()
        assertThat(jobs.map { it.posProductId }).containsExactlyInAnyOrder(POS_PRODUCT_ID, OTHER_POS_PRODUCT_ID)
        assertThat(jobs).allSatisfy { job -> assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken) }
    }

    @Test
    fun `does not publish on a selling plan change when the preorder app is not selected and date updates are off`() {
        turnOffPreorderDateUpdates()
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TITLE))

        onSellingPlansUpdated(setOf(POS_PRODUCT_ID))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish on a selling plan change when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.PREORDER_APP))

        onSellingPlansUpdated(setOf(POS_PRODUCT_ID))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `does not publish on a selling plan change when the brand syncs preorders as available to ship`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP, setOf(PreorderSignalSource.PREORDER_APP))

        onSellingPlansUpdated(setOf(POS_PRODUCT_ID))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `publishes a refresh that pushes dates when an unselected date source changes and date updates are on`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TAGS))

        onPosProductUpdated(productChangeSet(DbPosProduct::description, oldValue = null, newValue = "Ships in March"))

        val job = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().single()
        assertThat(job.pushDatesForPreordersAlreadyOnFaire).isTrue()
    }

    @Test
    fun `publishes a refresh that pushes dates when a variant name changes and date updates are on`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TAGS))

        onPosProductUpdated(optionChangeSet(DbPosProductOption::name, oldValue = "Red / March", newValue = "Red / April"))

        val job = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().single()
        assertThat(job.pushDatesForPreordersAlreadyOnFaire).isTrue()
    }

    @Test
    fun `publishes refreshes that push dates on a selling plan change when date updates are on`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TITLE))

        onSellingPlansUpdated(setOf(POS_PRODUCT_ID))

        val job = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().single()
        assertThat(job.pushDatesForPreordersAlreadyOnFaire).isTrue()
    }

    @Test
    fun `publishes a refresh that does not push dates when a selected source changes and date updates are off`() {
        turnOffPreorderDateUpdates()
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        onPosProductUpdated(productChangeSet(DbPosProduct::name, oldValue = "Lamp", newValue = "Preorder Lamp"))

        val job = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().single()
        assertThat(job.pushDatesForPreordersAlreadyOnFaire).isFalse()
    }

    @Test
    fun `publishes a refresh that does not push dates on a selling plan change when date updates are off`() {
        turnOffPreorderDateUpdates()
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.PREORDER_APP))

        onSellingPlansUpdated(setOf(POS_PRODUCT_ID))

        val job = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().single()
        assertThat(job.pushDatesForPreordersAlreadyOnFaire).isFalse()
    }

    @Test
    fun `does not publish when a date source changes and preorder sync is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, setOf(PreorderSignalSource.TAGS))

        onPosProductUpdated(productChangeSet(DbPosProduct::description, oldValue = null, newValue = "Ships in March"))

        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    private fun turnOffPreorderDateUpdates() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_DATE_UPDATES_261215, false)
    }

    private fun onSellingPlansUpdated(posProductIds: Set<Id<DbPosProduct>>) {
        listener.onSellingPlansUpdated(posLinkToken = brandsPosTester.posLinkToken!!, posProductIds = posProductIds)
    }

    private fun seedSetting(
        mode: PreorderProductSyncMode,
        sources: Set<PreorderSignalSource> = setOf(PreorderSignalSource.TITLE),
    ) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = mode,
                keywordsBySource = sources.associateWith { listOf("preorder") },
            )
        }
    }

    private fun softDeleteSignalSources() {
        transactor.callPrimary { session ->
            val dbPreorderSyncSetting = BrandLinkPreorderSyncSettingQueries
                .singleOrNullByBrandLinkId(session, brandsPosTester.getBrandLinkId())!!
            for (dbSignalSource in BrandLinkPreorderSignalSourceQueries.findBySettingId(session, dbPreorderSyncSetting.id)) {
                dbSignalSource.deleted = true
                session.update(dbSignalSource)
            }
        }
    }

    private fun onPosProductUpdated(changeSet: ChangeSet) {
        listener.onPosProductUpdated(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductId = POS_PRODUCT_ID,
            posProductChangeSet = changeSet,
        )
    }

    private fun <T> productChangeSet(property: KProperty<T>, oldValue: T, newValue: T): ChangeSet {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(property = property, oldValue = oldValue, newValue = newValue)
        return changeSet
    }

    private fun <T> optionChangeSet(property: KProperty<T>, oldValue: T, newValue: T): ChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        collectionChangeSet.trackUpdatedItem(POS_PRODUCT_OPTION_ID, productChangeSet(property, oldValue, newValue))
        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }
}
