package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSellingPlanSeeder
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREORDER_KEYWORD = "preorder"
private const val SELLING_PLAN_ONLY_OPTION_VALUE = "Blue"
private const val KEYWORD_AND_SELLING_PLAN_OPTION_VALUE = "Pre-order Red"
private const val DEFAULT_SHIP_WINDOW_START_DAYS = 30

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPreorderCreateFieldsServiceTest {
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
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var preorderSellingPlanSeeder: PreorderSellingPlanSeeder

    @Inject
    private lateinit var service: ShopifyPreorderCreateFieldsService

    private lateinit var posLinkId: Id<DbPosLink>

    private lateinit var brandLinkId: Id<DbBrandLink>

    private lateinit var posProductId: Id<DbPosProduct>

    private lateinit var posOptionIdsByValue: Map<String, Id<DbPosProductOption>>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        posLinkId = brandsPosTester.posLinkId!!
        brandLinkId = brandsPosTester.getBrandLinkId()
        posProductId = posProductDbSeeder.seed(posLinkId, name = "Linen Shirt")
        posOptionIdsByValue = transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosOptionsByValue = listOf(SELLING_PLAN_ONLY_OPTION_VALUE, KEYWORD_AND_SELLING_PLAN_OPTION_VALUE)
                .associateWith { optionValue -> createOption(session, dbPosProduct, optionValue) }
            preorderSellingPlanSeeder.seed(session, dbPosProduct.pos_link, dbPosOptionsByValue.values)
            dbPosOptionsByValue.mapValues { (_, dbPosOption) -> dbPosOption.id }
        }
    }

    @Test
    fun `resolves preorder fields and requires a draft for a flagged selling-plan-only preorder with a ship date`() {
        seedSetting(SellingPlanMatchHandling.FLAG_FOR_REVIEW)
        val sellingPlanOnlyOptionId = posOptionIdsByValue.getValue(SELLING_PLAN_ONLY_OPTION_VALUE)

        val preorderOptionsToCreate = checkNotNull(resolve())

        assertThat(preorderOptionsToCreate.preorderPosProductOptionIds)
            .containsExactlyInAnyOrderElementsOf(posOptionIdsByValue.values)
        assertThat(preorderOptionsToCreate.draftForReviewPosProductOptionIds).containsExactly(sellingPlanOnlyOptionId)
        assertThat(preorderOptionsToCreate.optionFieldsFor(sellingPlanOnlyOptionId)?.expectedShipDate).isNotNull()
        assertThat(preorderOptionsToCreate.appliedPosProductOptionIds)
            .containsExactlyInAnyOrderElementsOf(posOptionIdsByValue.values)
        assertThat(preorderOptionsToCreate.createAsDraft).isTrue()
    }

    @Test
    fun `does not require a draft for preorders with a ship date when the brand converts selling-plan-only matches`() {
        seedSetting(SellingPlanMatchHandling.CONVERT_TO_PREORDER)

        val preorderOptionsToCreate = checkNotNull(resolve())

        assertThat(preorderOptionsToCreate.draftForReviewPosProductOptionIds).isEmpty()
        assertThat(preorderOptionsToCreate.createAsDraft).isFalse()
    }

    private fun resolve(
        posProductOptionIdsToCreate: Collection<Id<DbPosProductOption>> = posOptionIdsByValue.values,
    ): PreorderOptionsToCreate? {
        return transactor.callPrimaryReadOnly { session ->
            service.resolve(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                dbPosProduct = session.load(posProductId),
                posProductOptionIdsToCreate = posProductOptionIdsToCreate,
            )
        }
    }

    private fun seedSetting(sellingPlanMatchHandling: SellingPlanMatchHandling) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(
                    PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD),
                    PreorderSignalSource.PREORDER_APP to listOf(),
                ),
                missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
                defaultShipWindowStartDaysAfterBecomingPreorder = DEFAULT_SHIP_WINDOW_START_DAYS,
                orderDeadline = PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
                sellingPlanMatchHandling = sellingPlanMatchHandling,
            )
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
        session.save(DbPosVariation(name = "Color", value = optionValue, posProductOption = dbOption, index = 0))
        return dbOption
    }
}
