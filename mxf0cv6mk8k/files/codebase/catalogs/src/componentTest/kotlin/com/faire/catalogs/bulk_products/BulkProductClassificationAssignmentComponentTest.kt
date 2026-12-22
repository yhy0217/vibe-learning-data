package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductDocumentsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductsRequestGuard
import com.faire.catalogs.bulk_products.service.BulkUploaderDocumentClassifier
import com.faire.catalogs.bulk_products.service.DocumentSheetLoader
import com.faire.catalogs.bulk_products.service.LoadedProductSheet
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BulkProductClassifyDocumentsRequest
import com.faire.proto.data.BulkProductClassifyDocumentsResponse
import com.faire.proto.data.BulkProductClassifyDocumentsResponse.DocumentClassification
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkUploadDocumentClassification.USER_TEMPLATE
import com.faire.proto.data.UserRole.ADMIN
import com.faire.proto.data.UserRole.MAKER
import com.faire.ratelimit.RateLimitConfiguration.BULK_UPLOADER_DOCUMENT_ACCESS_HOURLY
import com.faire.ratelimit.RateLimiter
import com.faire.ratelimit.RateLimiterFactory
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.FakeSettingHashModulo
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.test.DefaultFaireTestModule
import com.google.inject.Guice
import com.google.inject.Module
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val CONTROL_BUCKET_MODULO = 0
private const val TREATMENT_BUCKET_MODULO = 9_999
private const val RECORDING_FAILURE = "Assignment recorder unavailable"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductClassificationAssignmentComponentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(FakeAudienceProfileLookupModule)
            install(FakeCaffeineProviderModule())
            install(NoopStringTranslatorModule)
            bind<Transactor>().toInstance(FakeTransactor)
            install(TestSettingsModule())
        }
    }

    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var settings: Settings
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var experiment: LlmBulkUploadAndActionsExperiment
    @Inject private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder
    @Inject private lateinit var settingHashModulo: FakeSettingHashModulo

    private val brandToken = Token.generate<BRAND>()
    private val documentToken = Token.generate<DOCUMENT>()
    private val request = BulkProductClassifyDocumentsRequest(documentTokens = listOf(documentToken.id))
    private val expectedResponse = BulkProductClassifyDocumentsResponse(
        documentClassifications = listOf(
            DocumentClassification(documentToken = documentToken.id, classification = USER_TEMPLATE),
        ),
    )
    private val documentSheetLoader = mockk<DocumentSheetLoader>()
    private val service by lazy {
        RealBrandBulkProductService(
            brandBulkProductExportSizeChecker = mockk(),
            sessionDataProvider = sessionDataProvider,
            bulkProductsExportGenerator = mockk(),
            bulkProductsValidationOnlyTemplateGenerator = mockk(),
            importRunFactory = mockk(),
            transactor = mockk(),
            batchOperationFactory = mockk(),
            jobPublisher = mockk(),
            wireAdapter = mockk(),
            clock = clock,
            brandBulkProductsFileStore = mockk(),
            brandBulkProductImageFileStore = mockk(),
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(),
            shopPreferencesFetcher = mockk(),
            brandExportedCatalogFileStore = mockk(),
            brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider> {
                every { getDefaultLocaleKey(brandToken) } returns LocaleKey.ENGLISH
            },
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(),
            documentClassifier = BulkUploaderDocumentClassifier(mockk(), mockk(), documentSheetLoader, experiment),
            internalUserIdentityClient = mockk(),
            internalDocumentClient = mockk(),
            internalBrandCatalogUpdateRequisitionClient = mockk(),
            bulkProductImportRunSubmitter = mockk(),
            photoUploadsSaver = mockk(),
            bulkProductUploadPeteRecorder = mockk(),
        )
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `classifying a file records one assignment for the brand in either arm`(enabled: Boolean) {
        configureClassification(enabled)

        assertThat(classifyAction().classifyDocuments(brandToken.id, request)).isEqualTo(expectedResponse)
        assertOneAssignment()
    }

    @Test
    fun `classifying a file while editing as brand records for that brand`() {
        configureClassification(enabled = true)
        sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id, roles = listOf(ADMIN)),
            editingAsBrandToken = brandToken,
        )

        assertThat(classifyAction().classifyDocuments(brandToken.id, request)).isEqualTo(expectedResponse)
        assertOneAssignment()
    }

    @Test
    fun `classifying no files does not record an assignment`() {
        configureClassification(enabled = true)

        assertThat(classifyAction().classifyDocuments(brandToken.id, BulkProductClassifyDocumentsRequest()))
            .isEqualTo(BulkProductClassifyDocumentsResponse())
        settingAssignmentRecorder.assertNoAssignments(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
    }

    @Test
    fun `an assignment recording failure does not change the classification response`() {
        configureClassification(enabled = true)
        var assignmentAttempts = 0
        val failingSettings = mockk<Settings>()
        every {
            failingSettings.getAndRecordAssignment(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
        } answers {
            assignmentAttempts++
            throw IllegalStateException(RECORDING_FAILURE)
        }
        val failingExperiment = Guice.createInjector(Module { it.bind(Settings::class.java).toInstance(failingSettings) })
            .getInstance(LlmBulkUploadAndActionsExperiment::class.java)

        assertThat(classifyAction(failingExperiment).classifyDocuments(brandToken.id, request)).isEqualTo(expectedResponse)
        assertThat(assignmentAttempts).isEqualTo(1)
    }

    @Test
    fun `classifying a file directly through the service does not record an assignment`() {
        configureClassification(enabled = true)

        assertThat(service.classifyDocuments(brandToken, listOf(documentToken))).isEqualTo(expectedResponse)
        settingAssignmentRecorder.assertNoAssignments(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
    }

    private fun assertOneAssignment() {
        val setting = ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
        settingAssignmentRecorder.assertAssignments(setting, brandToken)
        assertThat(settingAssignmentRecorder.countAssignments(setting)).isEqualTo(1)
    }

    private fun configureClassification(enabled: Boolean) {
        val setting = ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
        settingsMutator.writeConfiguration(setting) {
            abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
        }
        settingHashModulo.setBucketSelectionModulo(setting, brandToken, if (enabled) TREATMENT_BUCKET_MODULO else CONTROL_BUCKET_MODULO)
        sessionDataProvider.set(user = BasicUser(token = Token.generate<USER>().id, roles = listOf(MAKER)), brandToken = brandToken)
        every {
            documentSheetLoader.load(documentToken, LocaleKey.ENGLISH, BULK_UPLOADER, readStoredResultWhenFormulaFails = enabled)
        } returns LoadedProductSheet.ReadFailure
    }

    private fun classifyAction(
        recordingExperiment: LlmBulkUploadAndActionsExperiment = experiment,
    ): BrandBulkProductDocumentsAction {
        val rateLimiter = mockk<RateLimiter> {
            every { tryAcquire(brandToken) } returns true
        }
        return BrandBulkProductDocumentsAction(
            brandBulkProductService = service,
            requestGuard = BrandBulkProductsRequestGuard(
                sessionDataProvider = sessionDataProvider,
                rateLimiterFactory = mockk<RateLimiterFactory> {
                    every { get(BULK_UPLOADER_DOCUMENT_ACCESS_HOURLY) } returns rateLimiter
                },
                capabilitiesClient = mockk(),
            ),
            llmBulkUploadAndActionsExperiment = recordingExperiment,
        )
    }
}
