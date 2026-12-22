package com.faire.shipping.documents

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.common.TokenType.USER
import com.faire.common.toInputStream
import com.faire.common.toToken
import com.faire.core.env.BackendConfigKey
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.DbBrandShippingAddressUpsDapCarrierAccount
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentDocumentUploadQueries
import com.faire.shipments.ShipmentsPurchasedWithDocumentBatchEvent
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipments.documents.ShipmentDocumentService
import com.faire.shipments.documents.ShipmentDocumentService.Companion.COMMERCIAL_INVOICE_FORM_TYPE
import com.faire.shipments.documents.ShipmentDocumentService.Companion.DHL_EXPRESS_UPLOAD_DELAY_MINUTES
import com.faire.shipments.documents.ShipmentDocumentService.Companion.NOT_ELIGIBLE_FAILURE_MESSAGE
import com.faire.shipments.documents.ShipmentDocumentService.ShipmentDocumentUploadMetaData
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.RunJobs
import com.faire.vendor.ups.api.FakeUpsServiceApi
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.MediaType.Companion.toMediaType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingShipmentDocumentsServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipmentDocumentService: ShipmentDocumentService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var easyPostShipmentFactory: DbEasyPostShipment.Factory

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var shippingDocumentTestUtils: ShippingDocumentTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var upsServiceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var dbBrandShippingAddressUpsDapCarrierAccountFactory: DbBrandShippingAddressUpsDapCarrierAccount.Factory

    @Inject
    private lateinit var secretConfigVars: SecretConfigVars

    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandOrderToken: Token<BRAND_ORDER>
    private lateinit var shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>
    private lateinit var shipmentTokens: List<Token<TokenType.SHIPMENT>>
    private lateinit var originAddressToken: Token<TokenType.ADDRESS>

    @BeforeEach
    fun setUp() {
        // Establish a brand order where we can upload documents to the carrier (simulating purchased via EasyPost)
        brandOrderToken = Token.generate<BRAND_ORDER>()
        brandToken = Token.generate<BRAND>()
        shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            token = brandOrderToken,
            brandToken = brandToken,
        )

        uploadSampleDocumentToS3()

        originAddressToken = shippingAddressSeeder.create()
        // Easypost shipment and commercial invoice are created/uploaded during shipment purchase
        transactor.callPrimary { session ->
            val dbEasyPostShipment = easyPostShipmentFactory.createOrUpdate(
                session = session,
                shipment = EasyPostShipment(
                    id = "shp_123",
                    forms = listOf(EasyPostForm(form_type = COMMERCIAL_INVOICE_FORM_TYPE, submitted_electronically = true)),
                    customs_info = EasyPostCustomsInfo(),
                ),
            )

            val dbShipment = shipmentFactory.create(
                session = session,
                trackingCode = "TRK123",
                brandOwnerToken = brandToken,
                originAddressToken = originAddressToken,
            )
            dbShipment.easyPostShipment = dbEasyPostShipment
            dbShipment.easyPostShipmentId = dbEasyPostShipment.shipmentId
            session.update(dbShipment)

            shipmentTokens = listOf(dbShipment.token)
        }
        upsServiceApis.values.filterIsInstance<FakeUpsServiceApi>().forEach { it.reset() }
    }

    @Test
    @RunJobs
    fun `uploads documents to UPS`() {
        // When - document upload is attempted for UPS
        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        // Then - successful upload results are stored in the database
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries
                .findByBatchToken(session, shipmentDocumentBatchToken)
            assertThat(dbShipmentDocumentUploads).hasSize(1)
            with(dbShipmentDocumentUploads.single()) {
                assertThat(wasSuccessful).isTrue()
                assertThat(errorMessage).isNull()
                assertThat(shipmentDocument.shipmentDocumentBatch.token).isEqualTo(shipmentDocumentBatchToken)
                assertThat(vendorBatchId).isNotNull() // batch succeeded
                assertThat(vendorDocumentId).isNotNull() // doc succeeded
            }
        }
    }

    @Test
    @RunJobs
    fun `does not upload documents when the batch belongs to a different brand order`() {
        val uploadIds = shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = Token.generate<BRAND_ORDER>(),
            ),
        )

        assertThat(uploadIds).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries
                .findByBatchToken(session, shipmentDocumentBatchToken)
            assertThat(dbShipmentDocumentUploads).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents with the DAP master service when the shipment provider is UPS DAP`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(regularUpsApi.lastUploadDocumentRequest).isNull()
        assertThat(regularUpsApi.lastPushDocumentsRequest).isNull()
        assertThat(upsDapApi.lastUploadDocumentRequest).isNotNull()
        assertThat(upsDapApi.lastPushDocumentsRequest).isNotNull()
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents when the purchase reports the UPS DAP carrier`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS_DAP,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(regularUpsApi.lastUploadDocumentRequest).isNull()
        assertThat(regularUpsApi.lastPushDocumentsRequest).isNull()
        assertThat(upsDapApi.lastUploadDocumentRequest).isNotNull()
        assertThat(upsDapApi.lastPushDocumentsRequest).isNotNull()
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents with the DAP master service even when the international DAP setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, false)
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(regularUpsApi.lastUploadDocumentRequest).isNull()
        assertThat(regularUpsApi.lastPushDocumentsRequest).isNull()
        assertThat(upsDapApi.lastUploadDocumentRequest).isNotNull()
        assertThat(upsDapApi.lastPushDocumentsRequest).isNotNull()
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents with the DAP master service when the brand order ship from country is not USA`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val franceUpsApi = upsServiceApis[UpsServiceAccount.UPS_FRA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.FRA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(franceUpsApi.lastUploadDocumentRequest).isNull()
        assertThat(franceUpsApi.lastPushDocumentsRequest).isNull()
        assertThat(upsDapApi.lastUploadDocumentRequest).isNotNull()
        assertThat(upsDapApi.lastPushDocumentsRequest).isNotNull()
    }

    @Test
    @RunJobs
    fun `uploads documents with the regular USA service for a non-DAP shipment when the international DAP setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, false)
        updateShipmentProvider(ShipmentCarrier.UPS)
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(regularUpsApi.lastUploadDocumentRequest).isNotNull()
        assertThat(regularUpsApi.lastPushDocumentsRequest).isNotNull()
        assertThat(upsDapApi.lastUploadDocumentRequest).isNull()
        assertThat(upsDapApi.lastPushDocumentsRequest).isNull()
    }

    @Test
    @RunJobs
    fun `falls back to the master account number when shipments in the batch belong to different brands`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = originAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
            )
        }
        val otherShipmentToken = transactor.callPrimary { session ->
            shipmentFactory.create(
                session = session,
                trackingCode = "TRK456",
                brandOwnerToken = Token.generate<BRAND>(),
                originAddressToken = originAddressToken,
                provider = ShipmentCarrier.UPS_DAP,
            ).token
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens + otherShipmentToken,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `falls back to the master account number when a shipment in the batch has no brand owner`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val unownedShipmentToken = transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = originAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
            )
            shipmentFactory.create(
                session = session,
                trackingCode = "TRK456",
                originAddressToken = originAddressToken,
                provider = ShipmentCarrier.UPS_DAP,
            ).token
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens + unownedShipmentToken,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `falls back to the master account number when a shipment in the batch has no origin address`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val originlessShipmentToken = transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = originAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
            )
            shipmentFactory.create(
                session = session,
                trackingCode = "TRK456",
                brandOwnerToken = brandToken,
                provider = ShipmentCarrier.UPS_DAP,
            ).token
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens + originlessShipmentToken,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents using the brand's own UPS account number when one is on file`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = originAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
                termsState = UpsDapTermsState.ACCEPTED,
            )
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo("24B295")
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo("24B295")
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents using the master account number when the exact address match has pending terms`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = originAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
                termsState = UpsDapTermsState.PENDING,
            )
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `does not fall back to another accepted account when the exact address match has pending terms`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val duplicateOriginAddressToken = shippingAddressSeeder.create()
        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = originAddressToken,
                carrierAccountId = "ca_pending",
                accountNumber = "24B295",
                termsState = UpsDapTermsState.PENDING,
            )
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = duplicateOriginAddressToken,
                carrierAccountId = "ca_accepted",
                accountNumber = "35C406",
                termsState = UpsDapTermsState.ACCEPTED,
            )
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents using the brand's own UPS account number when only the physical address matches`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val duplicateOriginAddressToken = shippingAddressSeeder.create()
        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = duplicateOriginAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
                termsState = UpsDapTermsState.ACCEPTED,
            )
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo("24B295")
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo("24B295")
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents using the master account number when only a pending physical address matches`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val duplicateOriginAddressToken = shippingAddressSeeder.create()
        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = duplicateOriginAddressToken,
                carrierAccountId = "ca_123",
                accountNumber = "24B295",
                termsState = UpsDapTermsState.PENDING,
            )
        }
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `uploads UPS DAP documents using the master account number when the brand has no UPS account number on file`() {
        updateShipmentProvider(ShipmentCarrier.UPS_DAP)
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val masterAccountNumber = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
            BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        ).unsafelyDecode()

        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.USA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        assertThat(upsDapApi.lastUploadDocumentRequest?.uploadRequest?.shipperNumber).isEqualTo(masterAccountNumber)
        assertThat(upsDapApi.lastPushDocumentsRequest?.pushToImageRepositoryRequest?.shipperNumber).isEqualTo(masterAccountNumber)
    }

    @Test
    @RunJobs
    fun `uploads documents to DHL`() {
        // When - document upload is attempted for UPS
        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.DHL_EXPRESS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.ITA,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        // Then - successful upload results are stored in the database
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries
                .findByBatchToken(session, shipmentDocumentBatchToken)
            assertThat(dbShipmentDocumentUploads).hasSize(1)
            with(dbShipmentDocumentUploads.single()) {
                assertThat(wasSuccessful).isTrue()
                assertThat(errorMessage).isNull()
                assertThat(shipmentDocument.shipmentDocumentBatch.token).isEqualTo(shipmentDocumentBatchToken)
                // DHL does no return ids
                assertThat(this.vendorBatchId).isNull()
                assertThat(this.vendorDocumentId).isNull()
            }
        }
    }

    @Test
    @RunJobs
    fun `does not upload documents when a commercial invoice was not submitted`() {
        // Absence of a commercial invoice indicates an intra-trade zone shipment, where customs
        // uploads are not required.
        transactor.callPrimary { session ->
            easyPostShipmentFactory.createOrUpdate(
                session = session,
                shipment = EasyPostShipment(
                    id = "shp_123",
                    forms = listOf(EasyPostForm(form_type = COMMERCIAL_INVOICE_FORM_TYPE, submitted_electronically = false)),
                    customs_info = EasyPostCustomsInfo(),
                ),
            )
        }

        // When - document upload is attempted for UPS
        shipmentDocumentService.uploadDocuments(
            carrier = ShipmentCarrier.UPS,
            shipmentDocumentBatchToken = shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.NLD,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
            ),
        )

        // Then - the upload is recorded as a not-eligible failure with no vendor ids
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries
                .findByBatchToken(session, shipmentDocumentBatchToken)
            assertThat(dbShipmentDocumentUploads).hasSize(1)
            with(dbShipmentDocumentUploads.single()) {
                assertThat(wasSuccessful).isFalse()
                assertThat(errorMessage).isEqualTo(NOT_ELIGIBLE_FAILURE_MESSAGE)
                assertThat(shipmentDocument.shipmentDocumentBatch.token).isEqualTo(shipmentDocumentBatchToken)
                assertThat(vendorBatchId).isNull()
                assertThat(vendorDocumentId).isNull()
            }
        }
    }

    @Test
    @RunJobs
    fun `does not upload documents to DHL before delay`() {
        // When - the shipping service receives an event with a 10-minute carrier upload delay
        eventBus.simulatePublish(
            ShipmentsPurchasedWithDocumentBatchEvent(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.ITA,
                carrier = ShipmentCarrier.DHL_EXPRESS,
                shipmentDocumentBatchToken = shipmentDocumentBatchToken,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
                carrierUploadDelayMinutes = DHL_EXPRESS_UPLOAD_DELAY_MINUTES,
            ),
        )

        // Then - the carrier upload is deferred and no upload results are stored before the delay elapses
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries
                .findByBatchToken(session, shipmentDocumentBatchToken)
            assertThat(dbShipmentDocumentUploads).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `uploads documents to DHL after delay`() {
        // Given - the shipping service receives an event with a 10-minute carrier upload delay
        eventBus.simulatePublish(
            ShipmentsPurchasedWithDocumentBatchEvent(
                shipmentTokens = shipmentTokens,
                shipFromCountry = Country.ITA,
                carrier = ShipmentCarrier.DHL_EXPRESS,
                shipmentDocumentBatchToken = shipmentDocumentBatchToken,
                expectedShipDate = clock.currentDateTime(),
                brandOrderToken = brandOrderToken,
                carrierUploadDelayMinutes = DHL_EXPRESS_UPLOAD_DELAY_MINUTES,
            ),
        )

        // When - the delay elapses and the rescheduled carrier upload job is processed
        clock.advance(DHL_EXPRESS_UPLOAD_DELAY_MINUTES.toLong(), TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // Then - the DHL carrier upload completes and the result is stored
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries
                .findByBatchToken(session, shipmentDocumentBatchToken)
            assertThat(dbShipmentDocumentUploads).hasSize(1)
            with(dbShipmentDocumentUploads.single()) {
                assertThat(wasSuccessful).isTrue()
                assertThat(errorMessage).isNull()
                assertThat(shipmentDocument.shipmentDocumentBatch.token).isEqualTo(shipmentDocumentBatchToken)
                // DHL does not return ids
                assertThat(this.vendorBatchId).isNull()
                assertThat(this.vendorDocumentId).isNull()
            }
        }
    }

    private fun updateShipmentProvider(provider: ShipmentCarrier) {
        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            dbShipment.provider = provider
            session.update(dbShipment)
        }
    }

    private fun uploadSampleDocumentToS3() {
        val certificateOfOriginFileContent = "Certificate of origin"
        val certificateOfOriginFileName = "CertOfOrigin.pdf"

        val documentNames = listOf(certificateOfOriginFileName)

        setUpBrandUserSession(brandToken)
        val response = shippingDocumentTestUtils.uploadShipmentDocumentBatch(
            brandOrderToken = brandOrderToken,
            documentTypes = documentNames.associateWith { ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN },
            documentStreams = listOf(certificateOfOriginFileContent.toInputStream()),
            documentNames = documentNames,
            documentMediaTypes = listOf("application/pdf".toMediaType()),
        )
        shipmentDocumentBatchToken = response.batch!!.token!!.toToken()
    }

    private fun setUpBrandUserSession(brandToken: Token<BRAND>): Token<USER> {
        val basicUser = shippingDocumentTestUtils.createBrandUserBasicUser(brandToken)
        sessionDataProvider.set(user = basicUser)
        return basicUser.token!!.toToken()
    }
}
