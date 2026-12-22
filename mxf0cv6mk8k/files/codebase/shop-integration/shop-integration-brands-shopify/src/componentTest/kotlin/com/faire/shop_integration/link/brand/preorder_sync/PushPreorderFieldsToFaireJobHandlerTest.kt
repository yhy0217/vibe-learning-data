package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.CreateInternalProductRequest
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val NEW_PREORDER_OPTION = "new-preorder"
private const val EXISTING_PREORDER_OPTION = "existing-preorder"
private const val EXISTING_PREORDER_SHIP_DATE = 1_800_000_000_000L
private val DEFAULT_SHIP_WINDOW = PreorderMissingShipWindowFallback.DefaultShipWindow(
    startDaysAfterBecomingPreorder = 30,
    windowDays = 14,
)
private const val ORDER_DEADLINE_DAYS_BEFORE_SHIP_WINDOW = 7

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PushPreorderFieldsToFaireJobHandlerTest {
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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var classifiedProductOptionFactory: DbPreorderSyncClassifiedProductOption.Factory

    @Inject
    private lateinit var posProductDbSeeder: PosProductDbSeeder

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var handler: PushPreorderFieldsToFaireJobHandler

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `sets the default ship window on new preorders, and records existing preorders as applied without pushing them`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)

        classifyAsPreorder(productToken, optionTokens.values.toSet())

        val jobRun = runJob(productToken, optionTokens.values.toSet())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val product = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct).single().product!!
        val shipWindowStart = LocalDate.ofInstant(clock.currentInstant(), ZoneOffset.UTC)
            .plusDays(DEFAULT_SHIP_WINDOW.startDaysAfterBecomingPreorder.toLong())
        assertThat(product.updateMask!!.paths).containsExactly("options")
        assertThat(product.options).singleElement().satisfies({ option ->
            assertThat(option.token).isEqualTo(optionTokens.getValue(NEW_PREORDER_OPTION).id)
            assertThat(option.orderabilityType).isEqualTo(OrderabilityType.PREORDER)
            assertThat(option.expectedShipDate).isEqualTo(PreorderDateFormatConverter.toEpochMillis(shipWindowStart))
            assertThat(option.expectedShipWindowDays).isEqualTo(DEFAULT_SHIP_WINDOW.windowDays.toLong())
            assertThat(option.stopSellingAt).isEqualTo(
                PreorderDateFormatConverter.toEpochMillis(
                    shipWindowStart.minusDays(ORDER_DEADLINE_DAYS_BEFORE_SHIP_WINDOW.toLong()),
                ),
            )
            assertThat(option.updateMask!!.paths).containsExactlyInAnyOrder(
                "orderabilityType",
                "expectedShipDate",
                "expectedShipWindowDays",
                "stopSellingAt",
            )
        })
        assertThat(findAppliedAtByOptionToken()).isEqualTo(
            mapOf(
                optionTokens.getValue(NEW_PREORDER_OPTION) to clock.currentInstant(),
                optionTokens.getValue(EXISTING_PREORDER_OPTION) to clock.currentInstant(),
            ),
        )
    }

    @Test
    fun `sets the Shopify ship date and the brand deadline on every option, including existing preorders`() {
        clock.setNow(DateTime.parse("2027-01-15T10:00:00Z"))
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        classifyAsPreorder(productToken, optionTokens.values.toSet(), posProductName = "Preorder Lamp, ships March 2027")

        val jobRun = runJob(productToken, optionTokens.values.toSet())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val options = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .single().product!!.options
        assertThat(options.map { it.token }).containsExactlyInAnyOrderElementsOf(optionTokens.values.map { it.id })
        assertThat(options).allSatisfy { option ->
            assertThat(option.expectedShipDate)
                .isEqualTo(PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 3, 1)))
            assertThat(option.expectedShipWindowDays).isEqualTo(30L)
            assertThat(option.stopSellingAt)
                .isEqualTo(PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 2, 22)))
        }
    }

    @Test
    fun `pushes the options of a job queued before preorderOptionTokensToPush existed`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        val newPreorderOptionToken = optionTokens.getValue(NEW_PREORDER_OPTION)
        classifyAsPreorder(productToken, setOf(newPreorderOptionToken))

        val jobRun = runJob(
            PushPreorderFieldsToFaireJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                faireProductToken = productToken,
                becamePreorderOptionTokens = setOf(newPreorderOptionToken),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val options = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .single().product!!.options
        assertThat(options.map { it.token }).containsExactly(newPreorderOptionToken.id)
    }

    @Test
    fun `records an option that is already a preorder on Faire as applied when there is nothing to push`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        val existingPreorderOptionToken = optionTokens.getValue(EXISTING_PREORDER_OPTION)
        classifyAsPreorder(productToken, setOf(existingPreorderOptionToken))

        val jobRun = runJob(productToken, setOf(existingPreorderOptionToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
        assertThat(findAppliedAtByOptionToken())
            .isEqualTo(mapOf(existingPreorderOptionToken to clock.currentInstant()))
    }

    @Test
    fun `leaves an undated option of a published product as it is`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        classifyAsPreorder(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        val jobRun = runJob(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
        assertThat(findAppliedAtByOptionToken().values).containsOnlyNulls()
    }

    @Test
    fun `leaves an undated option of an unpublished product as it is`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.UNPUBLISHED)
        classifyAsPreorder(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        val jobRun = runJob(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
        assertThat(findAppliedAtByOptionToken().values).containsOnlyNulls()
    }

    @Test
    fun `skips a published product when the brand imports preorders as drafts without a default ship window`() {
        seedSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        classifyAsPreorder(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        val jobRun = runJob(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
    }

    @Test
    fun `skips when the option is no longer classified as a preorder when the job runs`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        val newPreorderOptionToken = optionTokens.getValue(NEW_PREORDER_OPTION)
        classifyAsPreorder(productToken, setOf(newPreorderOptionToken), deleted = true)

        val jobRun = runJob(productToken, setOf(newPreorderOptionToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
    }

    @Test
    fun `skips a deleted Faire product as not found`() {
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        classifyAsPreorder(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))
        brandFaireInternalClient.softDeleteProductByToken(productToken)

        val jobRun = runJob(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("was not found")
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
    }

    @Test
    fun `skips when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        seedDefaultShipWindowSetting(missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW)
        val (productToken, optionTokens) = createFaireProduct(LifecycleState.PUBLISHED)
        classifyAsPreorder(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        val jobRun = runJob(productToken, setOf(optionTokens.getValue(NEW_PREORDER_OPTION)))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)).isEmpty()
    }

    private fun runJob(productToken: Token<PRODUCT>, optionTokens: Set<Token<PRODUCT_OPTION>>): JobRun {
        return runJob(
            PushPreorderFieldsToFaireJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                faireProductToken = productToken,
                preorderOptionTokensToPush = optionTokens,
            ),
        )
    }

    private fun runJob(job: PushPreorderFieldsToFaireJob): JobRun {
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        return handler.handle(job)
    }

    private fun findAppliedAtByOptionToken(): Map<Token<PRODUCT_OPTION>, Instant?> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPreorderSyncClassifiedProductOptionTable) {}
                .list()
                .associate { dbClassifiedOption -> dbClassifiedOption.faireProductOptionToken to dbClassifiedOption.appliedToFaireProductAt }
        }
    }

    private fun classifyAsPreorder(
        productToken: Token<PRODUCT>,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
        deleted: Boolean = false,
        posProductName: String = "Preorder Lamp",
    ) {
        val posProductId = posProductDbSeeder.seed(brandsPosTester.posLinkId!!, name = posProductName)
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            for (optionToken in optionTokens) {
                val dbPosProductOption = session.save(
                    posProductOptionFactory.createInstance(
                        dbPosLink = dbPosProduct.pos_link,
                        dbPosProduct = dbPosProduct,
                        externalId = "option-${optionToken.id}",
                        externalUpdatedAt = clock.currentInstant(),
                        transientJson = "{}",
                    ),
                )
                val dbClassifiedOption = classifiedProductOptionFactory.create(
                    session = session,
                    dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                    posProductOptionId = dbPosProductOption.id,
                    faireProductToken = productToken,
                    faireProductOptionToken = optionToken,
                )
                if (deleted) {
                    dbClassifiedOption.updateStatus(PreorderClassificationStatus.NOT_DETECTED_PREORDER)
                    session.update(dbClassifiedOption)
                }
            }
        }
    }

    private fun seedDefaultShipWindowSetting(missingShipWindowHandling: PreorderMissingShipWindowHandling) {
        seedSetting(
            missingShipWindowHandling = missingShipWindowHandling,
            defaultShipWindowStartDaysAfterBecomingPreorder = DEFAULT_SHIP_WINDOW.startDaysAfterBecomingPreorder,
            defaultShipWindowEndDaysAfterStart = DEFAULT_SHIP_WINDOW.windowDays,
            orderDeadline = PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = ORDER_DEADLINE_DAYS_BEFORE_SHIP_WINDOW,
        )
    }

    private fun seedSetting(
        missingShipWindowHandling: PreorderMissingShipWindowHandling,
        defaultShipWindowStartDaysAfterBecomingPreorder: Int? = null,
        defaultShipWindowEndDaysAfterStart: Int? = null,
        orderDeadline: PreorderOrderDeadline? = null,
        orderDeadlineDaysBeforeShipWindow: Int? = null,
    ) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf("preorder")),
                missingShipWindowHandling = missingShipWindowHandling,
                defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
                defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
                orderDeadline = orderDeadline,
                orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
            )
        }
    }

    private fun createFaireProduct(lifecycleState: LifecycleState): Pair<Token<PRODUCT>, Map<String, Token<PRODUCT_OPTION>>> {
        val productToken = brandFaireInternalClient.internalCreateProduct(
            CreateInternalProductRequest(
                brandToken = brandsPosTester.brandToken.id,
                product = CreateInternalProduct(
                    idempotenceToken = "lamp",
                    name = "Lamp",
                    lifecycleState = lifecycleState,
                    options = listOf(
                        CreateInternalProductOption(
                            idempotenceToken = NEW_PREORDER_OPTION,
                            lifecycleState = LifecycleState.PUBLISHED,
                            variations = listOf(Variation(name = "Color", value_ = "Red")),
                        ),
                        CreateInternalProductOption(
                            idempotenceToken = EXISTING_PREORDER_OPTION,
                            lifecycleState = LifecycleState.PUBLISHED,
                            variations = listOf(Variation(name = "Color", value_ = "Blue")),
                            orderabilityType = OrderabilityType.PREORDER,
                            expectedShipDate = EXISTING_PREORDER_SHIP_DATE,
                        ),
                    ),
                ),
            ),
        ).product!!.token!!.toToken<PRODUCT>()
        val optionTokens = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single { it.token == productToken.id }
            .options
            .associate { option -> option.idempotenceToken!! to option.token!!.toToken<PRODUCT_OPTION>() }
        return productToken to optionTokens
    }
}
