package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.jobs.InboundShipmentSubmitJob
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.OTHER_PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentValidationIssue.Code
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val VENDOR_INVENTORY_ID = "inv_1"
private const val OTHER_VENDOR_INVENTORY_ID = "inv_2"
private const val FULFILLMENT_BARCODE = "012345678905"
private const val BARCODE_LOOKUP_OPTION_COUNT = 501
private val NOW = DateTime(2026, 11, 3, 9, 0)
private val BRAND_TOKEN = Token.generate<BRAND>()
private val OTHER_BRAND_TOKEN = Token.generate<BRAND>()
private val SYNCING_PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val OTHER_SYNCING_PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val OTHER_BRAND_PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val NO_BARCODE_PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val OTHER_READY_PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSubmitterTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            StubCatalogsClientModule,
            TestJobPublisherModule(),
        )
        .build()

    private object StubCatalogsClientModule : KAbstractModule() {
        override fun configure() {
            bind<CatalogsServiceClient>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var fulfillmentInboundShipmentSubmitter: FulfillmentInboundShipmentSubmitter

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentProductVendorMatchDbSeeder: FulfillmentProductVendorMatchDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var catalogsServiceClient: CatalogsServiceClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Before
    fun setUp() {
        clearMocks(catalogsServiceClient)
        clock.setNow(NOW)
        val brandTokenByProductOptionToken = mapOf(
            PRODUCT_OPTION_TOKEN to BRAND_TOKEN,
            OTHER_PRODUCT_OPTION_TOKEN to OTHER_BRAND_TOKEN,
            SYNCING_PRODUCT_OPTION_TOKEN to BRAND_TOKEN,
            OTHER_SYNCING_PRODUCT_OPTION_TOKEN to BRAND_TOKEN,
            NO_BARCODE_PRODUCT_OPTION_TOKEN to BRAND_TOKEN,
        )
        val brandTokenByProductToken = mapOf(
            PRODUCT_TOKEN to BRAND_TOKEN,
            OTHER_BRAND_PRODUCT_TOKEN to OTHER_BRAND_TOKEN,
        )
        every { catalogsServiceClient.internalGetOwningBrands(any(), any()) } answers {
            val request = firstArg<InternalGetOwningBrandsRequest>()
            InternalGetOwningBrandsResponse(
                owningBrandProducts = request.productTokens.map { productToken ->
                    InternalGetOwningBrandsResponse.BrandProductPair(
                        brandToken = brandTokenByProductToken.getOrElse(productToken.toToken()) { BRAND_TOKEN }.id,
                        productToken = productToken,
                    )
                },
                owningBrandOptions = request.optionTokens.map { optionToken ->
                    InternalGetOwningBrandsResponse.BrandOptionPair(
                        brandToken = brandTokenByProductOptionToken.getOrElse(optionToken.toToken()) { BRAND_TOKEN }.id,
                        optionToken = optionToken,
                    )
                },
            )
        }
        every { catalogsServiceClient.getProductOptionFulfillmentPreferences(any()) } answers {
            GetProductFulfillmentPreferencesResponse(
                fulfillmentPreferencesByOptionToken = firstArg<GetProductFulfillmentPreferencesRequest>()
                    .productOptionTokens
                    .associateWith { optionToken -> fulfillmentPreferences(optionToken.toToken()) },
            )
        }
        fulfillmentProductVendorMatchDbSeeder.seed(
            vendorInventoryId = VENDOR_INVENTORY_ID,
            productOptionToken = PRODUCT_OPTION_TOKEN,
        )
    }

    @Test
    fun `a ready draft is submitted with each item's inventory id, a history row and a queued submit job`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        fulfillmentProductVendorMatchDbSeeder.seed(
            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
            productOptionToken = OTHER_READY_PRODUCT_OPTION_TOKEN,
        )

        val issues = submit(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                dangerousGoodsConfirmed = true,
                containers = listOf(
                    FulfillmentInboundShipmentDraftFactory.container(),
                    FulfillmentInboundShipmentDraftFactory.container(
                        trackingNumber = null,
                        items = listOf(
                            FulfillmentInboundShipmentDraftFactory.item(productOptionToken = OTHER_READY_PRODUCT_OPTION_TOKEN),
                        ),
                    ),
                ),
            ),
        )

        assertThat(issues).isEmpty()
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.SUBMITTED)
            assertThat(submittedAt).isEqualTo(NOW)
            assertThat(dangerousGoodsConfirmedAt).isEqualTo(NOW)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(associate { it.productOptionToken to it.vendorInventoryId }).isEqualTo(
                mapOf(
                    PRODUCT_OPTION_TOKEN to VENDOR_INVENTORY_ID,
                    OTHER_READY_PRODUCT_OPTION_TOKEN to OTHER_VENDOR_INVENTORY_ID,
                ),
            )
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            with(single()) {
                assertThat(fromStatus).isEqualTo(Status.DRAFT)
                assertThat(toStatus).isEqualTo(Status.SUBMITTED)
            }
        }
        assertThat(jobPublisher.publishedJobs(InboundShipmentSubmitJob::class.java))
            .containsExactly(InboundShipmentSubmitJob(inboundShipmentToken = inboundShipmentToken, brandToken = BRAND_TOKEN))
    }

    @Test
    fun `a failed shipment is moved back to draft and then submitted`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN, status = Status.FAILED)

        val issues = submit(inboundShipmentToken, FulfillmentInboundShipmentDraftFactory.draft(dangerousGoodsConfirmed = true))

        assertThat(issues).isEmpty()
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.SUBMITTED)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            assertThat(map { it.fromStatus to it.toStatus }).containsExactlyInAnyOrder(
                Status.FAILED to Status.DRAFT,
                Status.DRAFT to Status.SUBMITTED,
            )
        }
        assertThat(jobPublisher.publishedJobs(InboundShipmentSubmitJob::class.java))
            .containsExactly(InboundShipmentSubmitJob(inboundShipmentToken = inboundShipmentToken, brandToken = BRAND_TOKEN))
    }

    @Test
    fun `a draft with products still syncing to ShipBob is saved and its issues point at the saved containers`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)

        val issues = submit(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                dangerousGoodsConfirmed = true,
                containers = listOf(
                    FulfillmentInboundShipmentDraftFactory.container(
                        items = listOf(
                            FulfillmentInboundShipmentDraftFactory.item(),
                            FulfillmentInboundShipmentDraftFactory.item(productOptionToken = OTHER_SYNCING_PRODUCT_OPTION_TOKEN),
                        ),
                    ),
                    FulfillmentInboundShipmentDraftFactory.container(
                        trackingNumber = null,
                        items = listOf(
                            FulfillmentInboundShipmentDraftFactory.item(productOptionToken = SYNCING_PRODUCT_OPTION_TOKEN),
                        ),
                    ),
                ),
            ),
        )

        val containerTokenByNumber = fulfillmentInboundShipmentTestHelper.findLiveContainerTokensByNumber(
            inboundShipmentToken,
        )
        assertThat(issues).containsExactly(
            FulfillmentInboundShipmentValidationIssue(
                code = Code.PRODUCT_NOT_SYNCED,
                containerToken = containerTokenByNumber.getValue(1),
                productOptionToken = OTHER_SYNCING_PRODUCT_OPTION_TOKEN,
            ),
            FulfillmentInboundShipmentValidationIssue(
                code = Code.PRODUCT_NOT_SYNCED,
                containerToken = containerTokenByNumber.getValue(2),
                productOptionToken = SYNCING_PRODUCT_OPTION_TOKEN,
            ),
        )
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.DRAFT)
        }
        assertThat(jobPublisher.publishedJobs(InboundShipmentSubmitJob::class.java)).isEmpty()
    }

    @Test
    fun `a product option catalogs has no fulfillment barcode for is missing a barcode on its saved box`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)

        val issues = submit(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                dangerousGoodsConfirmed = true,
                containers = listOf(
                    FulfillmentInboundShipmentDraftFactory.container(
                        items = listOf(
                            FulfillmentInboundShipmentDraftFactory.item(productOptionToken = NO_BARCODE_PRODUCT_OPTION_TOKEN),
                        ),
                    ),
                ),
            ),
        )

        assertThat(issues).containsExactly(
            FulfillmentInboundShipmentValidationIssue(
                code = Code.MISSING_BARCODE,
                containerToken = fulfillmentInboundShipmentTestHelper.findLiveContainerTokensByNumber(inboundShipmentToken)
                    .getValue(1),
                productOptionToken = NO_BARCODE_PRODUCT_OPTION_TOKEN,
            ),
        )
    }

    @Test
    fun `barcodes are looked up 500 product options at a time`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val items = List(BARCODE_LOOKUP_OPTION_COUNT) {
            FulfillmentInboundShipmentDraftFactory.item(productOptionToken = Token.generate())
        }
        val barcodeRequests = mutableListOf<GetProductFulfillmentPreferencesRequest>()
        every { catalogsServiceClient.getProductOptionFulfillmentPreferences(capture(barcodeRequests)) } answers {
            GetProductFulfillmentPreferencesResponse()
        }

        submit(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                dangerousGoodsConfirmed = true,
                containers = listOf(FulfillmentInboundShipmentDraftFactory.container(items = items)),
            ),
        )

        assertThat(barcodeRequests.map { it.productOptionTokens.size }).containsExactly(500, 1)
    }

    @Test
    fun `a draft check failure is a bad request before any catalogs call`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val catalogsCalls = mutableListOf<String>()
        every { catalogsServiceClient.internalGetOwningBrands(any(), any()) } answers {
            catalogsCalls += "internalGetOwningBrands"
            InternalGetOwningBrandsResponse()
        }
        every { catalogsServiceClient.getProductOptionFulfillmentPreferences(any()) } answers {
            catalogsCalls += "getProductOptionFulfillmentPreferences"
            GetProductFulfillmentPreferencesResponse()
        }
        val requestedDraft = FulfillmentInboundShipmentDraftFactory.draft(
            dangerousGoodsConfirmed = true,
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(
                    items = listOf(FulfillmentInboundShipmentDraftFactory.item(), FulfillmentInboundShipmentDraftFactory.item()),
                ),
            ),
        )

        assertThatThrownBy { submit(inboundShipmentToken, requestedDraft) }
            .isBadRequest("Container 1 lists product option ${PRODUCT_OPTION_TOKEN.id} more than once")
        assertThat(catalogsCalls).isEmpty()
    }

    @Test
    fun `a product option owned by another brand is rejected before the draft is saved`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val requestedDraft = FulfillmentInboundShipmentDraftFactory.draft(
            dangerousGoodsConfirmed = true,
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(
                    items = listOf(FulfillmentInboundShipmentDraftFactory.item(productOptionToken = OTHER_PRODUCT_OPTION_TOKEN)),
                ),
            ),
        )

        assertThatThrownBy { submit(inboundShipmentToken, requestedDraft) }
            .isBadRequest("Product option ${OTHER_PRODUCT_OPTION_TOKEN.id} is not owned by this brand")
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) { assertThat(this).isEmpty() }
    }

    @Test
    fun `a product token owned by another brand is rejected before the draft is saved`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val requestedDraft = FulfillmentInboundShipmentDraftFactory.draft(
            dangerousGoodsConfirmed = true,
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(
                    items = listOf(FulfillmentInboundShipmentDraftFactory.item(productToken = OTHER_BRAND_PRODUCT_TOKEN)),
                ),
            ),
        )

        assertThatThrownBy { submit(inboundShipmentToken, requestedDraft) }
            .isBadRequest("Product ${OTHER_BRAND_PRODUCT_TOKEN.id} is not owned by this brand")
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) { assertThat(this).isEmpty() }
    }

    private fun fulfillmentPreferences(productOptionToken: Token<PRODUCT_OPTION>): FulfillmentPreferences =
        when (productOptionToken) {
            NO_BARCODE_PRODUCT_OPTION_TOKEN -> FulfillmentPreferences(
                productOptionToken = productOptionToken.id,
                fulfillmentBarcodes = listOf(" "),
            )
            else -> FulfillmentPreferences(
                productOptionToken = productOptionToken.id,
                fulfillmentBarcodes = listOf(FULFILLMENT_BARCODE),
            )
        }

    private fun submit(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        requestedDraft: FulfillmentInboundShipmentDraft,
    ): List<FulfillmentInboundShipmentValidationIssue> = fulfillmentInboundShipmentSubmitter.submit(
        brandToken = BRAND_TOKEN,
        inboundShipmentToken = inboundShipmentToken,
        requestedDraft = requestedDraft,
    )
}
