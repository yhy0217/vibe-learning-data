package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.DbBrandPosProductOptionImportMetadata
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class UnlinkShopifyVariantImportMetadataBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `unlinks a Faire-deleted option by clearing its import metadata flag`() {
        val posOptionId = createPausedFaireDeletedOptions(productIds = listOf(1)).single()

        runBackfill(listOf(posOptionId))

        assertThat(getImportMetadataPaused(posOptionId)).isFalse()
        assertThat(getMatchStatuses(posOptionId)).containsExactly(MatchStatus.DELETED_FROM_FAIRE)
        assertThat(isPosOptionDeleted(posOptionId)).isFalse()
    }

    @Test
    fun `dry run leaves the import metadata flag unchanged`() {
        val posOptionId = createPausedFaireDeletedOptions(productIds = listOf(1)).single()

        backfila.createDryRun<UnlinkShopifyVariantImportMetadataBackfill>(
            parameters = paramsFor(listOf(posOptionId)),
        ).execute()

        assertThat(getImportMetadataPaused(posOptionId)).isTrue()
    }

    @Test
    fun `skips an option that is matched to a live Faire option`() {
        createMatchedProducts(productIds = listOf(1))
        val posOptionId = getMatchedPosOptionId(getFaireProductTokens().single())
        markImportMetadataAsPaused(posOptionId)

        runBackfill(listOf(posOptionId))

        assertThat(getImportMetadataPaused(posOptionId)).isTrue()
    }

    @Test
    fun `skips a deleted POS option`() {
        val posOptionId = createPausedFaireDeletedOptions(productIds = listOf(1)).single()
        transactor.callPrimary { session ->
            val dbPosProductOption = session.load(posOptionId)
            dbPosProductOption.delete()
            session.update(dbPosProductOption)
        }
        markImportMetadataAsPaused(posOptionId)

        runBackfill(listOf(posOptionId))

        assertThat(getImportMetadataPaused(posOptionId)).isTrue()
    }

    @Test
    fun `only unlinks the listed options`() {
        val (targetOptionId, otherOptionId) = createPausedFaireDeletedOptions(productIds = listOf(1, 2))

        runBackfill(listOf(targetOptionId))

        assertThat(getImportMetadataPaused(targetOptionId)).isFalse()
        assertThat(getImportMetadataPaused(otherOptionId)).isTrue()
    }

    @Test
    fun `does not create import metadata when none exists`() {
        val posOptionId = createPausedFaireDeletedOptions(productIds = listOf(1)).single()
        deleteImportMetadata(posOptionId)

        runBackfill(listOf(posOptionId))

        assertThat(findImportMetadataPaused(posOptionId)).isNull()
    }

    private fun runBackfill(posOptionIds: List<Id<DbPosProductOption>>) {
        backfila.createWetRun<UnlinkShopifyVariantImportMetadataBackfill>(
            parameters = paramsFor(posOptionIds),
        ).execute()
    }

    private fun paramsFor(posOptionIds: List<Id<DbPosProductOption>>): UnlinkShopifyVariantImportMetadataBackfill.Params {
        val externalIds = transactor.callPrimaryReadOnly { session ->
            posOptionIds.map { session.load(it).external_id }
        }
        return UnlinkShopifyVariantImportMetadataBackfill.Params(
            brandLinkToken = brandsPosTester.brandLinkToken!!.id,
            posProductOptionExternalIds = externalIds.joinToString(","),
        )
    }

    private fun createPausedFaireDeletedOptions(productIds: List<Long>): List<Id<DbPosProductOption>> {
        createMatchedProducts(productIds)
        return getFaireProductTokens().map { faireToken ->
            val posOptionId = getMatchedPosOptionId(faireToken)
            markImportMetadataAsPaused(posOptionId)
            softDeleteFaireProductReplica(faireToken)
            posOptionId
        }
    }

    private fun createMatchedProducts(productIds: List<Long>) {
        for (productId in productIds) { shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = productId)) }
        shopifyIntegrationTester.runPullTasks()
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = DRAFT),
        )
    }

    private fun getFaireProductTokens(): List<Token<PRODUCT>> {
        return brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token!!.toToken() }
    }

    private fun getMatchedPosOptionId(faireProductToken: Token<PRODUCT>): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .pos_product_option!!
                .id
        }
    }

    private fun markImportMetadataAsPaused(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            val existing = findImportMetadataInSession(session, posProductOptionId)
            if (existing != null) {
                existing.wasMatchedAfterLastMadeAvailable = true
                session.update(existing)
            } else {
                session.save(
                    DbBrandPosProductOptionImportMetadata().apply {
                        brandLink = session.load(brandsPosTester.getBrandLinkId())
                        posProductOption = session.load(posProductOptionId)
                        wasMatchedAfterLastMadeAvailable = true
                    },
                )
            }
        }
    }

    private fun deleteImportMetadata(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            findImportMetadataInSession(session, posProductOptionId)?.let { session.delete(it) }
        }
    }

    private fun findImportMetadataPaused(posProductOptionId: Id<DbPosProductOption>): Boolean? {
        return transactor.callPrimaryReadOnly { session ->
            findImportMetadataInSession(session, posProductOptionId)?.wasMatchedAfterLastMadeAvailable
        }
    }

    private fun findImportMetadataInSession(
        session: ReadSession,
        posProductOptionId: Id<DbPosProductOption>,
    ): DbBrandPosProductOptionImportMetadata? {
        return BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
            session = session,
            brandLinkId = brandsPosTester.getBrandLinkId(),
            posProductOptionIds = listOf(posProductOptionId),
        )[posProductOptionId]
    }

    private fun getImportMetadataPaused(posProductOptionId: Id<DbPosProductOption>): Boolean {
        return checkNotNull(findImportMetadataPaused(posProductOptionId))
    }

    private fun getMatchStatuses(posProductOptionId: Id<DbPosProductOption>): List<MatchStatus> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionIds = listOf(posProductOptionId),
            ).map { it.match_status }
        }
    }

    private fun isPosOptionDeleted(posProductOptionId: Id<DbPosProductOption>): Boolean {
        return transactor.callPrimaryReadOnly { session -> session.load(posProductOptionId).deleted }
    }

    private fun softDeleteFaireProductReplica(faireProductToken: Token<PRODUCT>) {
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductToken,
        )
        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)
            dbFaireProduct.options.forEach { option ->
                option.lifecycle_state2 = SOFT_DELETED
                session.update(option)
            }
            dbFaireProduct.lifecycle_state2 = SOFT_DELETED
            session.update(dbFaireProduct)
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .filter { it.faire_product_option.productToken == faireProductToken }
                .forEach { match ->
                    match.recomputeMatchStatus()
                    session.update(match)
                }
        }
    }
}
