package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.persistence.toId
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderSellingPlan
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlan
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroup
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroupProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanCategory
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
import org.junit.jupiter.api.extension.ExtendWith

private const val PREORDER_KEYWORD = "preorder"
private val SELLING_PLAN_ONLY_OPTION_ID = 1L.toId<DbPosProductOption>()
private val SELLING_PLAN_AND_KEYWORD_OPTION_ID = 2L.toId<DbPosProductOption>()
private val NOT_PREORDER_OPTION_ID = 3L.toId<DbPosProductOption>()
private val PREORDER_SELLING_PLAN = PreorderSellingPlan(
    name = "Pre-order",
    fulfillmentTrigger = null,
    fulfillmentExactTime = null,
)

@ExtendWith(TestMetricsExtension::class)
@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPreorderClassificationServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var optionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var posProductDbSeeder: PosProductDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var service: ShopifyPreorderClassificationService

    @Inject
    private lateinit var sellingPlanGroupFactory: DbShopifySellingPlanGroup.Factory

    @Inject
    private lateinit var sellingPlanFactory: DbShopifySellingPlan.Factory

    @Inject
    private lateinit var sellingPlanGroupProductOptionFactory: DbShopifySellingPlanGroupProductOption.Factory

    private lateinit var posLinkId: Id<DbPosLink>

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        posLinkId = brandsPosTester.posLinkId!!
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `returns the options whose values match a title keyword when the brand syncs preorders as preorders`() {
        createSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, listOf(PREORDER_KEYWORD))
        val (productId, optionIds) = createProductWithOptions(listOf("Pre-order", "In stock"))

        assertThat(classify(productId)?.preorderPosProductOptionIds).containsExactly(optionIds.first())
    }

    @Test
    fun `records classification outcomes by variant and by signal source`() {
        createSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, listOf(PREORDER_KEYWORD))
        val (productId, _) = createProductWithOptions(listOf("Pre-order", "In stock", "Blue"))

        classify(productId)

        assertThatMetric(PreorderVariantClassificationMetric)
            .withLabels(
                PreorderVariantClassificationMetric.Labels.RESULT withValue
                    PreorderVariantClassificationMetric.Result.NOT_PREORDER,
            )
            .hasCountOf(2)
        assertThatMetric(PreorderSignalSourceClassificationMetric)
            .withLabels(
                PreorderSignalSourceClassificationMetric.Labels.SIGNAL_SOURCE withValue PreorderSignalSource.TITLE,
                PreorderSignalSourceClassificationMetric.Labels.RESULT withValue
                    PreorderSignalSourceClassificationMetric.Result.MATCHED,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records no classification outcomes when classification is skipped`() {
        val (productId, _) = createProductWithOptions(listOf("Pre-order"))

        classify(productId)

        assertThatMetric(PreorderVariantClassificationMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `skips classification when the brand syncs preorders as available to ship even with signal sources stored`() {
        createSetting(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP, listOf(PREORDER_KEYWORD))
        val (productId, _) = createProductWithOptions(listOf("Pre-order"))

        assertThat(classify(productId)?.preorderPosProductOptionIds).isNull()
    }

    @Test
    fun `skips classification when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        createSetting(PreorderProductSyncMode.SYNC_AS_PREORDER, listOf(PREORDER_KEYWORD))
        val (productId, _) = createProductWithOptions(listOf("Pre-order"))

        assertThat(classify(productId)?.preorderPosProductOptionIds).isNull()
    }

    @Test
    fun `skips classification when the brand has no preorder sync settings`() {
        val (productId, _) = createProductWithOptions(listOf("Pre-order"))

        assertThat(classify(productId)?.preorderPosProductOptionIds).isNull()
    }

    @Test
    fun `ignores deleted keywords`() {
        createSetting(
            PreorderProductSyncMode.SYNC_AS_PREORDER,
            listOf(PREORDER_KEYWORD, "presale"),
            deletedKeywords = setOf("presale"),
        )
        val (productId, optionIds) = createProductWithOptions(listOf("Pre-order", "Presale"))

        assertThat(classify(productId)?.preorderPosProductOptionIds).containsExactly(optionIds.first())
    }

    @Test
    fun `flags nothing as review only when the brand has no answer`() {
        assertThat(classifyWithSellingPlans(sellingPlanMatchHandling = null).reviewOnlyPosProductOptionIds).isEmpty()
    }

    @Test
    fun `reads the flag for review answer from the saved setting`() {
        val (productId, optionIds) = createProductWithSellingPlanOnlyOption(SellingPlanMatchHandling.FLAG_FOR_REVIEW)

        val classification = checkNotNull(classify(productId))

        assertThat(classification.preorderPosProductOptionIds).containsExactlyInAnyOrderElementsOf(optionIds)
        assertThat(classification.reviewOnlyPosProductOptionIds).containsExactly(optionIds.last())
    }

    @Test
    fun `reads the convert to preorder answer from the saved setting`() {
        val (productId, optionIds) = createProductWithSellingPlanOnlyOption(SellingPlanMatchHandling.CONVERT_TO_PREORDER)

        val classification = checkNotNull(classify(productId))

        assertThat(classification.preorderPosProductOptionIds).containsExactlyInAnyOrderElementsOf(optionIds)
        assertThat(classification.reviewOnlyPosProductOptionIds).isEmpty()
    }

    private fun createProductWithSellingPlanOnlyOption(
        sellingPlanMatchHandling: SellingPlanMatchHandling,
    ): Pair<Id<DbPosProduct>, List<Id<DbPosProductOption>>> {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(
                    PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD),
                    PreorderSignalSource.PREORDER_APP to listOf(),
                ),
                sellingPlanMatchHandling = sellingPlanMatchHandling,
            )
        }
        val (productId, optionIds) = createProductWithOptions(listOf("Pre-order", "Blue"))
        transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbGroup = sellingPlanGroupFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                externalId = "preorder-group",
                name = "Pre-order",
                merchantCode = "preorder-group",
                appId = null,
            )
            sellingPlanFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbSellingPlanGroup = dbGroup,
                externalId = "preorder-plan",
                name = "Pre-order",
                category = ShopifySellingPlanCategory.PRE_ORDER,
                fulfillmentTrigger = null,
                fulfillmentExactTime = null,
            )
            sellingPlanGroupProductOptionFactory.create(session, dbGroup, session.load(optionIds.last()))
        }
        return productId to optionIds
    }

    private fun classifyWithSellingPlans(
        sellingPlanMatchHandling: SellingPlanMatchHandling?,
    ): PreorderPosProductOptionClassification {
        return service.classifyPosProductOptions(
            keywordsBySignalSource = mapOf(
                PreorderSignalSource.PREORDER_APP to PreorderKeywords.of(setOf()),
                PreorderSignalSource.TITLE to PreorderKeywords.of(setOf(PREORDER_KEYWORD)),
            ),
            signalFields = ProductPreorderSignalFields(
                title = "Linen Shirt",
                descriptionHtml = null,
                tags = setOf(),
                templateSuffix = null,
                variants = listOf(
                    sellingPlanVariant(SELLING_PLAN_ONLY_OPTION_ID, optionValue = "Blue", hasPreorderSellingPlan = true),
                    sellingPlanVariant(
                        SELLING_PLAN_AND_KEYWORD_OPTION_ID,
                        optionValue = "Pre-order",
                        hasPreorderSellingPlan = true,
                    ),
                    sellingPlanVariant(NOT_PREORDER_OPTION_ID, optionValue = "Red", hasPreorderSellingPlan = false),
                ),
            ),
            sellingPlanMatchHandling = sellingPlanMatchHandling,
        )
    }

    private fun sellingPlanVariant(
        posProductOptionId: Id<DbPosProductOption>,
        optionValue: String,
        hasPreorderSellingPlan: Boolean,
    ): VariantPreorderSignalFields {
        return VariantPreorderSignalFields(
            posProductOptionId = posProductOptionId,
            optionValues = listOf(optionValue),
            preorderSellingPlans = if (hasPreorderSellingPlan) listOf(PREORDER_SELLING_PLAN) else listOf(),
        )
    }

    private fun classify(productId: Id<DbPosProduct>): PreorderPosProductOptionClassification? {
        return transactor.callPrimaryReadOnly { session ->
            service.classifyPosProductOptions(session, session.load(brandLinkId), session.load(productId))
        }
    }

    private fun createSetting(
        mode: PreorderProductSyncMode,
        keywords: List<String>,
        deletedKeywords: Set<String> = setOf(),
    ) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to keywords),
                deletedKeywords = deletedKeywords,
            )
        }
    }

    private fun createProductWithOptions(optionValues: List<String>): Pair<Id<DbPosProduct>, List<Id<DbPosProductOption>>> {
        val productId = posProductDbSeeder.seed(posLinkId, name = "Linen Shirt")
        return transactor.callPrimary { session ->
            val dbProduct = session.load(productId)
            productId to optionValues.map { optionValue -> createOption(session, dbProduct, optionValue).id }
        }
    }

    private fun createOption(session: WriteSession, dbProduct: DbPosProduct, optionValue: String): DbPosProductOption {
        val dbOption = session.save(
            optionFactory.createInstance(
                dbPosLink = session.load(posLinkId),
                dbPosProduct = dbProduct,
                externalId = "option-${Id.generate<DbPosProductOption>().id}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ),
        )
        session.save(DbPosVariation(name = "Availability", value = optionValue, posProductOption = dbOption, index = 0))
        return dbOption
    }
}
