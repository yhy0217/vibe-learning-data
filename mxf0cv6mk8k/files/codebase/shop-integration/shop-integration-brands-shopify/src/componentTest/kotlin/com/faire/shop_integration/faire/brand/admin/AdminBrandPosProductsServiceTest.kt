package com.faire.shop_integration.faire.brand.admin

import com.faire.api.isInstanceOf
import com.faire.brand.createBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.TestMySqlModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.persistence.load
import com.faire.persistence.schema_validators.AllTablesHavePrimaryKeySuppression
import com.faire.persistence.schema_validators.IndexNamesListIncludedColumnsSuppression
import com.faire.persistence.schema_validators.IndexesOnTokensAreUniqueSuppression
import com.faire.persistence.schema_validators.NoLargeDataTypesSuppression
import com.faire.persistence.schema_validators.NoRedundantIndexSuppression
import com.faire.persistence.schema_validators.UniqueIndexesAreProperlyNamedSuppression
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.shop_integration.AdminPosProduct
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SYNC
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.UNMATCHED
import com.faire.shop_integration.GetPosProductsResponse
import com.faire.shop_integration.IncludeLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.faire.brand.BrandEventConsumer
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.syncjobs.jobs.DbSyncJobRun
import com.faire.test.shop_integration.TestBrandsShopifyEntitiesModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminBrandPosProductsServiceTest {
    @MiskTestModule
    val module = AdminBrandPosProductsServiceTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var adminBrandPosProductsService: AdminBrandPosProductsService

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dbPosLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var dbBrandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var dbPosProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var dbFaireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var dbFaireBrandProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var dbBrandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var migratorService: TestMigratorService

    @BeforeEach
    fun migrateDatabase() {
        migratorService.startService()
    }

    @Test
    fun `returns a list of paginated products ordered by name`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        seedPosProduct(posLinkId, externalId = "1", name = "Product 1")
        seedPosProduct(posLinkId, externalId = "2", name = "Product 2")
        seedPosProduct(posLinkId, externalId = "3", name = "Product 3")

        val firstPageResponse = getPosProducts(brandToken, page = 1, pageSize = 2)

        with(firstPageResponse.paginationData!!) {
            assertThat(pageSize).isEqualTo(2)
            assertThat(pageCount).isEqualTo(2)
            assertThat(pageNumber).isEqualTo(1)
        }
        with(firstPageResponse.posProducts) {
            assertThat(first().name).isEqualTo("Product 1")
            assertThat(last().name).isEqualTo("Product 2")
            assertThat(count()).isEqualTo(2)
        }

        val secondPageResponse = getPosProducts(brandToken, page = 2, pageSize = 2)

        with(secondPageResponse) {
            assertThat(paginationData!!.pageNumber).isEqualTo(2)
            assertThat(posProducts.single().name).isEqualTo("Product 3")
        }
    }

    @Test
    fun `filters by case-insensitive substring match in name`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        seedPosProduct(posLinkId, externalId = "1", name = "RANDOM NAMES")
        seedPosProduct(posLinkId, externalId = "2", name = "Product 1")

        val response = getPosProducts(brandToken, query = "name")

        assertThat(response.posProducts.single().name).isEqualTo("RANDOM NAMES")
    }

    @Test
    fun `filters by exact external id`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        seedPosProduct(posLinkId, externalId = "111", name = "Product 1")
        seedPosProduct(posLinkId, externalId = "222", name = "Product 2")

        val response = getPosProducts(brandToken, query = "111")

        assertThat(response.posProducts.single().externalId).isEqualTo("111")
    }

    @Test
    fun `returns no results when the requested page is past the last page`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        seedPosProduct(posLinkId, externalId = "1", name = "Product 1")

        val response = getPosProducts(brandToken, page = 4, pageSize = 2)

        with(response) {
            assertThat(paginationData!!.pageNumber).isEqualTo(4)
            assertThat(posProducts).isEmpty()
        }
    }

    @Test
    fun `returns products sorted alphabetically`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        seedPosProduct(posLinkId, externalId = "1", name = "bbb")
        seedPosProduct(posLinkId, externalId = "2", name = "aaa")
        seedPosProduct(posLinkId, externalId = "3", name = "ccc")

        val response = getPosProducts(brandToken, pageSize = 3)

        assertThat(response.posProducts.map { it.name }).isSorted()
    }

    @Test
    fun `throws when the brand has no pos link`() {
        val unlinkedBrandToken = Token.generate<BRAND>()

        assertThatThrownBy { getPosProducts(unlinkedBrandToken) }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `get pos product details throws when the brand has no pos link`() {
        val unlinkedBrandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            getPosProductDetails(unlinkedBrandToken, externalId = "111")
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `get pos product details throws when the pos product does not exist`() {
        val brandToken = Token.generate<BRAND>()
        seedLinkedBrand(brandToken)

        assertThatThrownBy {
            getPosProductDetails(brandToken, externalId = "missing")
        }.isInstanceOf<EntityNotFoundException>()
    }

    @Test
    fun `get pos product details populates product-level name, description, tags, and images`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, brandLinkId) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(
            posLinkId,
            externalId = "123",
            name = "Product Title",
            description = "A great product",
            tags = setOf("a", "b"),
        )
        addPosProductImage(posProductId, url = "http://www.example.com/image.png")
        val matchedOptionId = seedPosProductOption(posProductId, externalId = "opt-1", name = "Option 1")
        seedMatchedOption(brandLinkId, matchedOptionId, sku = "SKU-1")

        val posProduct = getPosProductDetails(brandToken, externalId = "123")

        with(posProduct) {
            assertThat(externalId).isEqualTo("123")
            assertThat(name).isEqualTo("Product Title")
            assertThat(description).isEqualTo("A great product")
            assertThat(tags.map { it.name }).containsExactlyInAnyOrder("a", "b")
            assertThat(linked).isTrue()
        }
        with(posProduct.images.single()) {
            assertThat(sequence).isEqualTo(0)
            assertThat(url).isEqualTo("http://www.example.com/image.png")
        }
    }

    @Test
    fun `get pos product details maps option weight, price, and sku fields`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId, externalId = "123", name = "Product")
        seedPosProductOption(
            posProductId,
            externalId = "opt-1",
            name = "Option 1",
            sku = "SKU-1",
            mass = 1.0,
            massUnit = MassUnit.POUNDS,
            priceMinor = 10_00L,
        )

        val option = getPosProductDetails(brandToken, externalId = "123").options.single()

        with(option) {
            assertThat(sku).isEqualTo("SKU-1")
            assertThat(weight).isEqualTo(Weight(1.0, MassUnit.POUNDS))
            assertThat(prices.single()).isEqualToUSD(10_00L)
        }
    }

    @Test
    fun `get pos product details populates match details for a matched option and leaves unmatched options without a match`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, brandLinkId) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId, externalId = "123", name = "Product")
        val matchedOptionId = seedPosProductOption(posProductId, externalId = "matched", name = "Matched Option")
        seedPosProductOption(posProductId, externalId = "unmatched", name = "Unmatched Option")
        seedMatchedOption(
            brandLinkId = brandLinkId,
            posProductOptionId = matchedOptionId,
            productName = "Faire Product",
            optionName = "Faire Option",
            sku = "SKU-1",
        )

        val options = getPosProductDetails(brandToken, externalId = "123").options.associateBy { it.name }

        with(options.getValue("Matched Option").match!!) {
            assertThat(sku).isEqualTo("SKU-1")
            assertThat(product_name).isEqualTo("Faire Product")
            assertThat(product_option_name).isEqualTo("Faire Option")
            assertThat(matchSource).isEqualTo(AUTOMATIC_BY_SYNC)
            assertThat(matchStatus).isEqualTo(MATCHED)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
        }
        assertThat(options.getValue("Unmatched Option").match).isNull()
    }

    @Test
    fun `get pos product details filters options by the onlyIncludeDeleted flag and preserves their persisted match status`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, brandLinkId) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId, externalId = "123", name = "Product")
        val deletedOptionId = seedPosProductOption(
            posProductId,
            externalId = "deleted",
            name = "Deleted Option",
            deleted = true,
        )
        seedPosProductOption(posProductId, externalId = "active", name = "Active Option")
        // The match is created against an option that is already deleted, so it is persisted as UNMATCHED, matching
        // the real recomputation that happens when a previously-matched option is deleted on the POS side.
        seedMatchedOption(
            brandLinkId = brandLinkId,
            posProductOptionId = deletedOptionId,
            productName = "Faire Product",
            optionName = "Faire Option",
            sku = "SKU-1",
        )

        val activeOptions = getPosProductDetails(brandToken, externalId = "123").options
        assertThat(activeOptions.single().externalId).isEqualTo("active")

        val deletedOptions = getPosProductDetails(brandToken, externalId = "123", onlyIncludeDeleted = true).options
        with(deletedOptions.single()) {
            assertThat(externalId).isEqualTo("deleted")
            assertThat(match!!.matchStatus).isEqualTo(UNMATCHED)
        }
    }

    private fun seedLinkedBrand(brandToken: Token<BRAND>): Pair<Id<DbPosLink>, Id<DbBrandLink>> {
        serviceEventFixture.createBrand(token = brandToken)

        return transactor.callPrimary { session ->
            val dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken)
            val dbPosLink = dbPosLinkFactory.create(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-${brandToken.id}",
                    accessToken = "test-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())

            val dbBrandLink = dbBrandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = dbFaireBrand,
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()

            session.save(dbPosLink)
            session.save(dbBrandLink)

            dbPosLink.id to dbBrandLink.id
        }
    }

    private fun seedPosProduct(
        posLinkId: Id<DbPosLink>,
        externalId: String,
        name: String,
        description: String? = null,
        tags: Set<String> = setOf(),
    ): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, externalId).apply {
                this.name = name
                this.description = description
                status = "active"
                external_updated_at = clock.currentInstant()
            }
            session.save(dbPosProduct)
            if (tags.isNotEmpty()) {
                dbPosProduct.setTagsV2(session, tags)
            }
            dbPosProduct.id
        }
    }

    private fun addPosProductImage(posProductId: Id<DbPosProduct>, url: String) {
        transactor.callPrimary { session ->
            val dbPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = null,
                externalUrl = url,
                externalId = null,
                status = DbPosImageV2.Status.READY,
            )
            session.load(posProductId).imagesV2 = mutableListOf(dbPosImage)
        }
    }

    private fun seedPosProductOption(
        posProductId: Id<DbPosProduct>,
        externalId: String,
        name: String,
        sku: String? = null,
        mass: Double? = null,
        massUnit: MassUnit? = null,
        priceMinor: Long? = null,
        deleted: Boolean = false,
    ): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosProductOption = dbPosProductOptionFactory.createInstance(
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                externalId = externalId,
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ).apply {
                this.name = name
                this.sku = sku
                this.mass = mass
                this.mass_unit = massUnit
            }
            session.save(dbPosProductOption)

            if (priceMinor != null) {
                session.save(DbPosProductOptionPrice(dbPosProduct.pos_link.id, dbPosProductOption, "USD", priceMinor))
            }
            if (deleted) {
                dbPosProductOption.delete()
            }

            dbPosProductOption.id
        }
    }

    private fun seedMatchedOption(
        brandLinkId: Id<DbBrandLink>,
        posProductOptionId: Id<DbPosProductOption>,
        sku: String,
        productName: String = "Faire Product",
        optionName: String = "Faire Option",
        matchSource: BrandMatchSource = AUTOMATIC_BY_SYNC,
    ): Id<DbBrandProductOptionMatch> {
        return transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            val dbFaireBrandProduct = dbFaireBrandProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = dbBrandLink.faire_brand.token,
                name = productName,
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            val dbFaireBrandProductOption = dbFaireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbFaireBrandProduct,
                token = Token.generate(),
                name = optionName,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbFaireBrandProductOption.sku = sku
            dbFaireBrandProductOption.lifecycle_state2 = PUBLISHED
            session.save(dbFaireBrandProductOption)

            dbBrandProductOptionMatchFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                dbFaireBrandProductOption = dbFaireBrandProductOption,
                dbPosProductOption = session.load(posProductOptionId),
                matchSourceData = DbBrandProductOptionMatch.Factory.MatchSourceData.Simple(matchSource),
            ).id
        }
    }

    private fun getPosProductDetails(
        brandToken: Token<BRAND>,
        externalId: String,
        onlyIncludeDeleted: Boolean = false,
    ): AdminPosProduct {
        return linkScoping.inFaireBrandScope(brandToken, useReplica = true) {
            adminBrandPosProductsService.getPosProductDetails(
                externalId = externalId,
                onlyIncludeDeletedOptions = onlyIncludeDeleted,
            ).posProduct!!
        }
    }

    private fun getPosProducts(
        brandToken: Token<BRAND>,
        query: String? = null,
        page: Int = 1,
        pageSize: Int = 2,
        onlyIncludeDeleted: Boolean = false,
        includeLinkState: IncludeLinkState = IncludeLinkState.ANY,
    ): GetPosProductsResponse {
        return linkScoping.inFaireBrandScope(brandToken, useReplica = true) {
            adminBrandPosProductsService.getPosProductsPaginated(
                query = query,
                oneBasedPageNumber = page,
                pageSize = pageSize,
                onlyIncludeDeleted = onlyIncludeDeleted,
                includeLinkState = includeLinkState,
            )
        }
    }
}

private const val SERVICE_NAME = "shop-integration"

/**
 * Mirrors the schema-validator suppressions in [com.faire.test.shop_integration.TestBrandsShopifyModule] for the
 * tables this test's entity graph touches; see that module if MySQL schema validation starts failing here.
 */
internal object AdminBrandPosProductsServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = SERVICE_NAME,
                webConfig = WebConfig(port = 0),
                installSettings = true,
            ),
        )
        install(TestMySqlModule(SERVICE_NAME))
        install(TestBrandsShopifyEntitiesModule)
        install(EntitiesModule(DbSyncJobRun::class))
        install(TestJobPublisherModule())
        install(BatchEventConsumerModule.create<BrandEventConsumer>())
        bindSchemaValidatorSuppressions()
    }

    private fun bindSchemaValidatorSuppressions() {
        bindSet<NoLargeDataTypesSuppression> {
            toInstance(NoLargeDataTypesSuppression("brand_catalog_imports", "failure_json"))
            toInstance(NoLargeDataTypesSuppression("faire_brand_products", "description"))
            toInstance(NoLargeDataTypesSuppression("faire_order_items", "product_description"))
            toInstance(NoLargeDataTypesSuppression("pos_locations", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_order_items", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_orders", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_product_categories", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_product_options", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_products", "json"))
            toInstance(NoLargeDataTypesSuppression("quickbooks_links", "access_token"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_changes", "adjustment"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_changes", "physical_count"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_changes", "transfer"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_counts", "json"))
            toInstance(NoLargeDataTypesSuppression("shopify_custom_collections", "json"))
            toInstance(NoLargeDataTypesSuppression("shopify_collects", "json"))
        }
        bindSet<AllTablesHavePrimaryKeySuppression> {
            toInstance(AllTablesHavePrimaryKeySuppression("brand_catalog_import_product_tags"))
        }
        bindSet<IndexesOnTokensAreUniqueSuppression> {
            toInstance(IndexesOnTokensAreUniqueSuppression("brand_suggested_product_option_matches", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("debug_logged_tokens", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("faire_addresses", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("faire_brand_order_items", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("faire_brands", "idx__sync_setting__token"))
        }
        bindSet<UniqueIndexesAreProperlyNamedSuppression> {
            toInstance(UniqueIndexesAreProperlyNamedSuppression("brand_link_default_user_infos", "idx_brand_link"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression("brand_product_matches", "idx_brand_link_id__product_id"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression("brand_product_matches", "unq_pos_product_id"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "load_test_pos_product_categories",
                    indexName = "idx_square_id__pos_link_id",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression("pos_product_categories", "idx_square_id__pos_link_id"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "shopify_customer_matches",
                    indexName = "idx_retailer_token__brand_link_id",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression("square_inventory_changes", "idx_unique_identifier"))
        }
        bindSet<IndexNamesListIncludedColumnsSuppression> {
            toInstance(IndexNamesListIncludedColumnsSuppression("batch_operation_items", "idx_batch_operation_id"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_inbound_application_links",
                    indexName = "unq_brand_inbound_application_oken",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("brand_link_default_user_infos", "idx_brand_link"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_product_option_matches",
                    indexName = "unq_faire_option_id__pos_option_id__brand_link_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "load_test_pos_product_categories",
                    indexName = "idx_square_id__pos_link_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "load_test_pos_product_categories",
                    indexName = "unq_square_catalog_items_pos_link_id_square_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "load_test_pos_products",
                    indexName = "unq_square_catalog_items_pos_link_id_square_id",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("pos_product_categories", "idx_square_id__pos_link_id"))
            toInstance(IndexNamesListIncludedColumnsSuppression("pos_product_options", "idx_catalog_item_id__pos_link_id"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_option_matches",
                    indexName = "idx_external_id__retailer_link_id__is_current",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("product_option_matches", "idx_pos_item_variation_id"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_option_matches",
                    indexName = "idx_pos_link_id__retailer_product_match_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_option_matches",
                    indexName = "unq_pos_item_variation_id__pos_link_id",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("square_inventory_changes", "idx_created_at"))
            toInstance(IndexNamesListIncludedColumnsSuppression("square_inventory_changes", "idx_unique_identifier"))
        }
        bindSet<NoRedundantIndexSuppression> {
            toInstance(NoRedundantIndexSuppression("brand_links", "idx_faire_brand_id"))
            toInstance(NoRedundantIndexSuppression("brand_order_issue_report_matches", "idx_brand_order_match_id"))
            toInstance(NoRedundantIndexSuppression("brand_order_matches", "idx_pos_order_id"))
            toInstance(NoRedundantIndexSuppression("brand_product_matches", "idx_brand_link_id"))
            toInstance(NoRedundantIndexSuppression("brand_product_option_matches", "idx_brand_link_id"))
            toInstance(NoRedundantIndexSuppression("brand_product_option_matches", "idx_faire_product_option_id"))
            toInstance(NoRedundantIndexSuppression("faire_addresses", "idx_token"))
            toInstance(NoRedundantIndexSuppression("faire_brands", "idx__sync_setting__token"))
            toInstance(NoRedundantIndexSuppression("faire_brand_order_items", "idx_brand_order_id"))
            toInstance(NoRedundantIndexSuppression("load_test_pos_product_option_prices", "idx_pos_product_option_id"))
            toInstance(NoRedundantIndexSuppression("pos_links", "idx_merchant_id_pos_type"))
            toInstance(NoRedundantIndexSuppression("product_option_matches", "idx_pos_item_variation_id"))
            toInstance(NoRedundantIndexSuppression("product_option_matches", "idx_retailer_link_id"))
            toInstance(NoRedundantIndexSuppression("task_runs", "idx_name"))
            toInstance(NoRedundantIndexSuppression("timestamp_iterators", "idx__set_at"))
        }
    }
}
