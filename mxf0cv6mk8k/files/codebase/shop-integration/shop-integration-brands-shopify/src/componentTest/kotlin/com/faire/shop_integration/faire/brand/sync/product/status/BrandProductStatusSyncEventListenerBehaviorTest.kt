package com.faire.shop_integration.faire.brand.sync.product.status

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.persistence.toId
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandProductStatusSyncEventListener
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.product_match.FaireProductLifecycleStateChangedJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkReleaseStatuses
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.google.inject.Module
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class BrandProductStatusSyncEventListenerBehaviorTest {
    private val imageId = 1.toId<DbPosImageV2>()
    private val optionId = 1.toId<DbPosProductOption>()
    private val brandToken: Token<BRAND> = Token.generate()

    @MiskTestModule
    val module: Module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<JobPublisher>().to<NoopJobPublisher>()
            }

            @Provides
            @Singleton
            fun provideNoopJobPublisher(): NoopJobPublisher = NoopJobPublisher()
        },
    )

    @Inject
    private lateinit var listener: BrandProductStatusSyncEventListener

    @Inject
    private lateinit var jobPublisher: NoopJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandLinkReleaseStatusesFactory: DbBrandLinkReleaseStatuses.Factory

    @Inject
    private lateinit var posProductDbSeeder: PosProductDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-${brandToken.id}",
                    accessToken = "access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf<LinkCapability>(),
                    appInstalledAt = null,
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, dbPosLink)
            posLinkId = dbPosLink.id
            posLinkToken = dbPosLink.token

            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
            dbBrandLink.releaseStatuses = brandLinkReleaseStatusesFactory.create(
                session = session,
                brandLink = dbBrandLink,
                productAutoCreationAndStatusSyncReleased = true,
            )
            session.save(dbBrandLink)
        }

        jobPublisher.clear()
    }

    @Test
    fun `publishes a push with the correct payload when a product transitions from deleted to undeleted`() {
        val seededProductId = seedPosProduct(status = ShopifyProduct.Status.active.name, deleted = true)
        val expectedPosLinkToken = posLinkToken

        onPosProductUpdated(seededProductId, deletedChangedTo(newValue = false).toChangeSet())

        val job = assertOneJobPublished()
        with(job) {
            assertThat(posLinkToken).isEqualTo(expectedPosLinkToken)
            assertThat(posProductId).isEqualTo(seededProductId)
            assertThat(shopifyProductStatusChange).isEqualTo(ShopifyProduct.Status.active)
        }
    }

    @Test
    fun `does not publish when status sync is not released for the pos link`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801, value = false)
        val posProductId = seedPosProduct(status = ShopifyProduct.Status.active.name, deleted = true)

        onPosProductUpdated(posProductId, deletedChangedTo(newValue = false).toChangeSet())

        assertNoJobsPublished()
    }

    @Test
    fun `does not publish when nothing relevant changed on an active product`() {
        val posProductId = seedPosProduct(status = ShopifyProduct.Status.active.name, deleted = false)

        onPosProductUpdated(posProductId, ChangeSet.EMPTY)

        assertNoJobsPublished()
    }

    @Test
    fun `publishes a push when options have changed on an active product`() {
        val posProductId = seedPosProduct(status = ShopifyProduct.Status.active.name, deleted = false)

        onPosProductUpdated(posProductId, optionsAdded().toChangeSet())

        assertOneJobPublished()
    }

    @Test
    fun `publishes a push when images were added on an active product`() {
        val posProductId = seedPosProduct(status = ShopifyProduct.Status.active.name, deleted = false)

        onPosProductUpdated(posProductId, imagesChanged(added = setOf(imageId)).toChangeSet())

        assertOneJobPublished()
    }

    @Test
    fun `does not publish when images were only updated or removed`() {
        val posProductId = seedPosProduct(status = ShopifyProduct.Status.active.name, deleted = false)
        val updatedImageId = 2.toId<DbPosImageV2>()

        onPosProductUpdated(
            posProductId,
            imagesChanged(
                removed = setOf(imageId),
                updated = mapOf(updatedImageId to imageUrlChangedTo(newValue = NEW_IMAGE_URL)),
            ).toChangeSet(),
        )

        assertNoJobsPublished()
    }

    @Test
    fun `does not publish when the product is not active even if images and options changed`() {
        val posProductId = seedPosProduct(status = ShopifyProduct.Status.draft.name, deleted = false)

        val changeSet = MutableChangeSet()
        changeSet += optionsAdded()
        changeSet += imagesChanged(added = setOf(imageId))

        onPosProductUpdated(posProductId, changeSet)

        assertNoJobsPublished()
    }

    private fun seedPosProduct(status: String?, deleted: Boolean): Id<DbPosProduct> {
        return posProductDbSeeder.seed(dbPosLinkId = posLinkId, status = status, deleted = deleted)
    }

    private fun onPosProductUpdated(posProductId: Id<DbPosProduct>, changeSet: ChangeSet) {
        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )
    }

    private fun assertNoJobsPublished() {
        assertThat(takePublishedJobs()).isEmpty()
    }

    private fun assertOneJobPublished(): FaireProductLifecycleStateChangedJob {
        return takePublishedJobs().single()
    }

    private fun takePublishedJobs(): List<FaireProductLifecycleStateChangedJob> = jobPublisher.takePublishedJobs()

    private fun deletedChangedTo(newValue: Boolean): PropertyChange =
        PropertyChange.Scalar(property = DbPosProduct::deleted, oldValue = !newValue, newValue = newValue)

    private fun imageUrlChangedTo(newValue: String): ChangeSet {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(
            property = DbPosImageV2::externalUrl,
            oldValue = OLD_IMAGE_URL,
            newValue = newValue,
        )
        return changeSet
    }

    private fun optionsAdded(): PropertyChange {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>(added = setOf(optionId))
        return PropertyChange.Collection(DbPosProduct::options, collectionChangeSet)
    }

    private fun imagesChanged(
        added: Collection<Id<DbPosImageV2>> = setOf(),
        removed: Collection<Id<DbPosImageV2>> = setOf(),
        updated: Map<Id<DbPosImageV2>, ChangeSet> = mapOf(),
    ): PropertyChange {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>(
            added = added,
            removed = removed,
            updated = updated,
        )
        return PropertyChange.Collection(DbPosProduct::imagesV2, collectionChangeSet)
    }
}

private const val OLD_IMAGE_URL = "http://example.com/old.png"
private const val NEW_IMAGE_URL = "http://example.com/new.png"

private fun PropertyChange.toChangeSet(): ChangeSet {
    val changeSet = MutableChangeSet()
    changeSet += this
    return changeSet
}
