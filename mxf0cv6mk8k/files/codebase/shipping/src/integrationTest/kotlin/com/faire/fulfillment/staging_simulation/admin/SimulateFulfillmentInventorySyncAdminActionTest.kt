package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.time.TestClock
import com.faire.fulfillment.staging_simulation.SimulatedFulfillmentVendorIds
import com.faire.fulfillment.staging_simulation.StagingFulfillmentCreateOrUpdateProductJobHandler
import com.faire.fulfillment.staging_simulation.StagingFulfillmentDeactivateVendorVariantJobHandler
import com.faire.fulfillment.staging_simulation.StagingFulfillmentProductMatchGuard
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Product
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.FulfillmentSetting
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.ProductionFulfillmentVendorPushModule
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.jobs.PushFulfillmentRequestToVendorJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItem
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.task.FulfillmentRequestPushCandidates
import com.faire.shipping.fulfillment.task.PushFulfillmentRequestsToVendorTask
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.GetSimulatedFulfillmentInventoryResponse
import com.faire.shipping.proto.SimulateFulfillmentInventorySyncRequest
import com.faire.shipping.proto.SimulateFulfillmentInventorySyncResponse
import com.faire.shipping.proto.SimulatedVendorInventoryItem
import com.faire.shipping.proto.SimulatedVendorInventoryItemResult.Outcome
import com.faire.tasks.TestTaskRunner
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant.Companion.STATUS_ID_INACTIVE
import com.google.inject.Provider
import com.google.inject.spi.Elements
import com.google.inject.spi.InstanceBinding
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val VENDOR_INVENTORY_ID = "12345"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentInventorySyncAdminActionTest {
    @MiskTestModule
    private val module = InventorySyncSimulationTestModule()

    @Inject
    private lateinit var action: SimulateFulfillmentInventorySyncAdminAction

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var dbFulfillmentRequestItemFactory: DbFulfillmentRequestItem.Factory

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var catalogsInventoryRPCServiceClient: FakeCatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stagingCreateOrUpdateProductJobHandler: StagingFulfillmentCreateOrUpdateProductJobHandler

    @Inject
    private lateinit var stagingDeactivateVendorVariantJobHandler: StagingFulfillmentDeactivateVendorVariantJobHandler

    @Inject
    private lateinit var fulfillmentVendorClient: FulfillmentVendorClient

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var matchGuard: StagingFulfillmentProductMatchGuard

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @BeforeEach
    fun setup() {
        catalogsInventoryRPCServiceClient.clearRequests()
        sessionDataProvider.set(BasicUser(isEmployee = true))
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026, false)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117, false)
    }

    @Test
    fun `simulateInventorySync applies vendor quantities through the inventory sync pipeline`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = 6)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val catalogProductToken = product.token!!.toToken<PRODUCT>()
        val matchToken = createProductVendorMatch(catalogProductToken, optionToken)

        val response = simulate(brandToken, optionToken, vendorOnHandQuantity = 5)

        val resetRequest = catalogsInventoryRPCServiceClient
            .takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits)
            .single()
        with(resetRequest) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(quantities.keys).containsExactly(optionToken.id)
            assertThat(quantities.getValue(optionToken.id).onHand)
                .isEqualTo(InventoryQuantity.Quantity.get(30).toProto())
            assertThat(changeSource).isEqualTo(ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE.toProto())
        }
        with(response.results.single()) {
            assertThat(productOptionToken).isEqualTo(optionToken.id)
            assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
            assertThat(outcome).isEqualTo(Outcome.FULFILLED_BY_FAIRE)
            assertThat(faireOnHandQuantity).isEqualTo(30L)
        }
        assertThat(response.scheduledInventorySyncEnabled).isTrue()
        val match = vendorMatches(catalogProductToken).single()
        assertThat(match.token).isEqualTo(matchToken)
        assertThat(match.vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
    }

    @Test
    fun `simulateInventorySync reports when scheduled inventory sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.INVENTORY_SYNC,
                enabled = false,
            )
        }
        val product = buildProduct(brandToken, unitMultiplier = 1)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        createProductVendorMatch(product.token!!.toToken(), optionToken)

        val response = simulate(brandToken, optionToken, vendorOnHandQuantity = 5)

        assertThat(response.scheduledInventorySyncEnabled).isFalse()
        assertThat(response.results.single().outcome).isEqualTo(Outcome.FULFILLED_BY_FAIRE)
    }

    @Test
    fun `simulateInventorySync rejects quantities that overflow when multiplied by the unit multiplier`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = Long.MAX_VALUE)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        assertThatThrownBy {
            simulate(brandToken, optionToken, vendorOnHandQuantity = 2)
        }.isBadRequest(
            "quantity overflows when multiplied by unit multiplier: ${optionToken.id}",
        )
        assertThat(catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits))
            .isEmpty()
        assertThat(vendorMatches(product.token!!.toToken())).isEmpty()
    }

    @Test
    fun `simulateInventorySync creates simulated ShipBob mappings and applies vendor quantities for unmapped options`() {
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117, true)
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = 1)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = simulate(brandToken, optionToken, vendorOnHandQuantity = 50, fulfillableQuantity = 9, exceptionQuantity = 4)

        assertThat(response.inFlightFormulaApplied).isTrue()
        val result = response.results.single()
        with(result) {
            assertThat(productOptionToken).isEqualTo(optionToken.id)
            assertThat(vendorInventoryId).startsWith(SimulatedFulfillmentVendorIds.PREFIX)
            assertThat(outcome).isEqualTo(Outcome.FULFILLED_BY_FAIRE)
            assertThat(faireOnHandQuantity).isEqualTo(5L)
        }
        assertThat(catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits))
            .hasSize(1)
        val listedOptions = listInventory(brandToken).options
        assertThat(listedOptions.single().vendorInventoryId).isEqualTo(result.vendorInventoryId)
        val matches = vendorMatches(product.token!!.toToken())
        assertThat(matches.map { it.productOptionToken }).containsExactlyInAnyOrder(null, optionToken)
        assertThat(matches.single { it.productOptionToken == null }.vendorProductId).startsWith(SimulatedFulfillmentVendorIds.PREFIX)
        assertThat(matches.single { it.productOptionToken == optionToken }.vendorInventoryId).isEqualTo(result.vendorInventoryId)
    }

    @Test
    fun `simulator extends a simulated base match but does not extend a real one`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val unmappedProduct = buildProduct(brandToken, unitMultiplier = 1)
        val simulatedProduct = buildProduct(brandToken, unitMultiplier = 1)
        val realBaseToken = unmappedProduct.token!!.toToken<PRODUCT>()
        val simulatedBaseToken = simulatedProduct.token!!.toToken<PRODUCT>()
        val realMatch = createProductVendorMatch(realBaseToken, productOptionToken = null)
        val simulatedMatch = createProductVendorMatch(
            productToken = simulatedBaseToken,
            productOptionToken = null,
            vendorProductId = "${SimulatedFulfillmentVendorIds.PREFIX}product",
        )
        val unmappedOption = unmappedProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val simulatedOption = simulatedProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        assertThat(simulate(brandToken, unmappedOption, vendorOnHandQuantity = 5).results.single().vendorInventoryId).isNull()
        assertThat(vendorMatches(realBaseToken).map { it.token }).containsExactly(realMatch)

        val result = simulate(brandToken, simulatedOption, vendorOnHandQuantity = 5).results.single()
        val matches = vendorMatches(simulatedBaseToken)
        assertThat(matches.map { it.productOptionToken }).containsExactlyInAnyOrder(null, simulatedOption)
        assertThat(matches.single { it.productOptionToken == null }.token).isEqualTo(simulatedMatch)
        assertThat(result.vendorInventoryId).startsWith(SimulatedFulfillmentVendorIds.PREFIX)
        assertThat(matches.single { it.productOptionToken == simulatedOption }.vendorInventoryId).isEqualTo(result.vendorInventoryId)
    }

    @Test
    fun `staging handlers skip matches created by the inventory simulator`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = 1)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        simulate(brandToken, optionToken, vendorOnHandQuantity = 5)
        assertThat(
            stagingCreateOrUpdateProductJobHandler.handle(
                FulfillmentCreateOrUpdateProductJob(brandToken, productToken, productOptionDetails = listOf()),
            ),
        ).isEqualTo(JobRun.skip("Product ${productToken.id} has a simulated ShipBob vendor match"))
        assertThat(
            stagingDeactivateVendorVariantJobHandler.handle(
                FulfillmentDeactivateVendorVariantJob(brandToken, productToken, optionToken),
            ),
        ).isEqualTo(JobRun.skip("Product ${productToken.id} has a simulated ShipBob vendor match"))
    }

    @Test
    fun `staging variant deactivation still reaches ShipBob for a real match`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentVendorClient.createVendorProduct(
                brandToken = brandToken,
                product = FulfillmentCreateProductRequest(
                    productToken = productToken,
                    name = "Test Product",
                    unitMultiplier = 1,
                    madeInCountry = null,
                    options = listOf(
                        FulfillmentCreateProductOption(
                            productOptionToken = optionToken,
                            name = "Test Option",
                            hasTesters = false,
                            sku = "TEST-SKU",
                            gtin = "TEST-GTIN",
                            tariffCode = "1234567890",
                        ),
                    ),
                ),
                authorization = fulfillmentVendorClient.resolveAuthorization(brandToken),
            )
            stagingDeactivateVendorVariantJobHandler.handle(
                FulfillmentDeactivateVendorVariantJob(brandToken, productToken, optionToken),
            )
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        val variantId = shipbobServiceApi.getLastCreatedProduct().variants.single().id
        assertThat(shipbobServiceApi.getVariantStatusId(variantId)).isEqualTo(STATUS_ID_INACTIVE)
    }

    @Test
    fun `staging scheduled push excludes either simulated ID while production does not`() {
        val realMatch = createProductVendorMatch(Token.generate(), Token.generate())
        val simulatedInventoryMatch = createProductVendorMatch(
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            vendorInventoryId = "${SimulatedFulfillmentVendorIds.PREFIX}inventory",
            vendorProductId = VENDOR_INVENTORY_ID,
        )
        val simulatedProductMatch = createProductVendorMatch(
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            vendorInventoryId = "23456",
            vendorProductId = "${SimulatedFulfillmentVendorIds.PREFIX}product",
        )
        val realRequest = createRequest(listOf(realMatch), quantity = 1, pushStatus = PushStatus.NOT_PUSHED)
        val simulatedRequest = createRequest(listOf(simulatedInventoryMatch), quantity = 1, pushStatus = PushStatus.NOT_PUSHED)
        val mixedRequest = createRequest(listOf(realMatch, simulatedProductMatch), quantity = 1, pushStatus = PushStatus.NOT_PUSHED)
        jobPublisher.clearAllJobs()

        taskRunner.runTask<PushFulfillmentRequestsToVendorTask>()

        assertThat(jobPublisher.publishedJobs<PushFulfillmentRequestToVendorJob>())
            .containsExactly(PushFulfillmentRequestToVendorJob(realRequest))

        val productionCandidates = Elements.getElements(ProductionFulfillmentVendorPushModule)
            .filterIsInstance<InstanceBinding<*>>()
            .mapNotNull { it.instance as? FulfillmentRequestPushCandidates }
            .single()
        val productionTokens = transactor.callPrimaryReadOnly { productionCandidates.findTokens(it, clock.currentDateTime()) }
        assertThat(productionTokens).containsExactlyInAnyOrder(realRequest, simulatedRequest, mixedRequest)
    }

    @Test
    fun `simulator and staging product jobs defer when their brand is locked`() {
        val brandToken = Token.generate<BRAND>()
        val product = buildProduct(brandToken, unitMultiplier = 1)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val job = FulfillmentCreateOrUpdateProductJob(brandToken, productToken, productOptionDetails = listOf())

        val jobRun = matchGuard.tryWithBrandLock(brandToken) {
            assertThatThrownBy {
                simulate(brandToken, optionToken, vendorOnHandQuantity = 5)
            }.isConflict("A vendor sync is in progress for this brand. Retry the simulation.")
            stagingCreateOrUpdateProductJobHandler.handle(job)
        }

        assertThat(jobRun).isEqualTo(
            JobRun.tryLater(
                message = "Simulated vendor match lock is held for brand ${brandToken.id}",
                duration = Duration.ofSeconds(2),
            ),
        )
        assertThat(listInventory(brandToken).options.single().vendorInventoryId).isNull()
        val response = simulate(brandToken, optionToken, vendorOnHandQuantity = 5)
        assertThat(response.results.single().vendorInventoryId).startsWith(SimulatedFulfillmentVendorIds.PREFIX)
    }

    @Test
    fun `simulateInventorySync applies the in flight formula when the brand flag is on`() {
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117, true)
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = 6)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val matchToken = createProductVendorMatch(product.token!!.toToken(), optionToken)
        createRequest(listOf(matchToken), quantity = 3, pushStatus = PushStatus.PUSHED)

        val response = simulate(
            brandToken,
            optionToken,
            vendorOnHandQuantity = 50,
            fulfillableQuantity = 10,
            exceptionQuantity = 4,
        )

        assertThat(response.inFlightFormulaApplied).isTrue()
        with(response.results.single()) {
            assertThat(outcome).isEqualTo(Outcome.FULFILLED_BY_FAIRE)
            assertThat(faireOnHandQuantity).isEqualTo(54L)
        }
    }

    @Test
    fun `simulateInventorySync skips product options that do not belong to the brand`() {
        val requestBrandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(otherBrandToken)
        val otherBrandProduct = buildProduct(otherBrandToken, unitMultiplier = 1)
        val otherBrandOptionToken = otherBrandProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = simulate(requestBrandToken, otherBrandOptionToken, vendorOnHandQuantity = 5)

        assertThat(response.results.single().outcome).isEqualTo(Outcome.SKIPPED)
        assertThat(catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits))
            .isEmpty()
    }

    @Test
    fun `listInventory returns unsynced catalog options for the brand`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = 6)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = listInventory(brandToken)

        with(response.options.single()) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(optionToken.id)
            assertThat(unitMultiplier).isEqualTo(6L)
            assertThat(vendorInventoryId).isNull()
        }
        assertThat(response.scheduledInventorySyncEnabled).isTrue()
    }

    @Test
    fun `listInventory includes a ShipBob inventory id when a vendor match exists`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = buildProduct(brandToken, unitMultiplier = 1)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        createProductVendorMatch(product.token!!.toToken(), optionToken)

        val response = listInventory(brandToken)

        assertThat(response.options.single().productOptionToken).isEqualTo(optionToken.id)
        assertThat(response.options.single().vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
    }

    @Test
    fun `simulateInventorySync is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val response = endpointInvoker.post(
            path = "/api/v3/shipping/admin/fulfillment/simulate-inventory-sync",
            request = SimulateFulfillmentInventorySyncRequest(
                brandToken = brandToken.id,
                items = listOf(
                    SimulatedVendorInventoryItem(
                        productOptionToken = optionToken.id,
                        vendorOnHandQuantity = 5,
                    ),
                ),
            ),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `simulateInventorySync is forbidden for admins without the required capability`() {
        setAdminUserWithoutCapability()
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val response = endpointInvoker.post(
            path = "/api/v3/shipping/admin/fulfillment/simulate-inventory-sync",
            request = SimulateFulfillmentInventorySyncRequest(
                brandToken = brandToken.id,
                items = listOf(
                    SimulatedVendorInventoryItem(
                        productOptionToken = optionToken.id,
                        vendorOnHandQuantity = 5,
                    ),
                ),
            ),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
        assertThat(catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits))
            .isEmpty()
    }

    @Test
    fun `listInventory is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()
        val brandToken = Token.generate<BRAND>()

        val response = endpointInvoker.get(
            path = "/api/v3/shipping/admin/fulfillment/simulate-inventory-sync",
            queries = mapOf("brand_token" to brandToken.id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `listInventory is forbidden for admins without the required capability`() {
        setAdminUserWithoutCapability()

        val response = endpointInvoker.get(
            path = "/api/v3/shipping/admin/fulfillment/simulate-inventory-sync",
            queries = mapOf("brand_token" to Token.generate<BRAND>().id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
    }

    private fun setAdminUserWithoutCapability() {
        val userToken = Token.generate<USER>()
        sessionDataProvider.setAdminUser(userToken)
        capabilitiesClient.setUserCapabilities(userToken, setOf(CapabilityEnum.DEFAULT_EMPLOYEE))
    }

    private fun listInventory(brandToken: Token<BRAND>): GetSimulatedFulfillmentInventoryResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            action.listInventory(brandToken)
        }
    }

    private fun simulate(
        brandToken: Token<BRAND>,
        optionToken: Token<PRODUCT_OPTION>,
        vendorOnHandQuantity: Long,
        fulfillableQuantity: Long? = null,
        exceptionQuantity: Long? = null,
    ): SimulateFulfillmentInventorySyncResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            action.simulateInventorySync(
                SimulateFulfillmentInventorySyncRequest(
                    brandToken = brandToken.id,
                    items = listOf(
                        SimulatedVendorInventoryItem(
                            productOptionToken = optionToken.id,
                            vendorOnHandQuantity = vendorOnHandQuantity,
                            fulfillableQuantity = fulfillableQuantity,
                            exceptionQuantity = exceptionQuantity,
                        ),
                    ),
                ),
            )
        }
    }

    private fun buildProduct(brandToken: Token<BRAND>, unitMultiplier: Long): Product {
        return actionScopedRequestInformationProvider.enteringActionScope {
            productBuilderProvider.get()
                .setUnitMultiplier(unitMultiplier)
                .build(brandToken = brandToken)
        }
    }

    private fun createProductVendorMatch(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
        vendorInventoryId: String = VENDOR_INVENTORY_ID,
        vendorProductId: String = vendorInventoryId,
    ): Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES> {
        return transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = productOptionToken,
                vendorProductId = vendorProductId,
                vendorInventoryId = vendorInventoryId,
                syncedAt = clock.currentDateTime(),
            ).token
        }
    }

    private fun vendorMatches(productToken: Token<PRODUCT>): List<VendorMatchRow> =
        transactor.callPrimaryReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.listByProductTokens(session, FulfillmentVendor.SHIPBOB, listOf(productToken))
                .map { VendorMatchRow(it.token, it.productOptionToken, it.vendorProductId, it.vendorInventoryId) }
        }

    private fun createRequest(
        vendorMatchTokens: List<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
        quantity: Long,
        pushStatus: PushStatus,
    ): Token<FULFILLMENT_REQUEST> {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        return transactor.callPrimary { session ->
            val requestToken = dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = Token.generate<ADDRESS>(),
                startFulfillmentAt = clock.currentDateTime().minusSeconds(1),
                totalOrderValue = moneyOf(10_000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = fulfillmentOrderToken.id,
                pushStatus = pushStatus,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token
            for (vendorMatchToken in vendorMatchTokens) {
                dbFulfillmentRequestItemFactory.create(
                    session = session,
                    fulfillmentRequestToken = requestToken,
                    fulfillmentProductVendorMatchToken = vendorMatchToken,
                    fulfillmentQuantity = quantity,
                    itemType = FulfillmentRequestItemType.REGULAR,
                )
            }
            requestToken
        }
    }
}

private data class VendorMatchRow(
    val token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val vendorProductId: String,
    val vendorInventoryId: String,
)

private class InventorySyncSimulationTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestShippingCrdbAppModule()).with(
                TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
            ),
        )
        install(FaireAuthModule())
    }
}
