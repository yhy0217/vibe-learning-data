package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.service.BulkUploaderDocumentClassifier
import com.faire.catalogs.bulk_products.service.DocumentSheetLoader
import com.faire.catalogs.bulk_products.service.LoadedProductSheet
import com.faire.catalogs.bulk_products.service.NotAFaireTemplateReason
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.mapper.config.MapperConfig
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductClassifyDocumentsResponse.DocumentClassification
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkUploadDocumentClassification
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

private const val ENGLISH_CELL_ERROR_MESSAGE = "We couldn’t read the value in cell C5. Replace it with a plain " +
    "value, without formulas or errors like #N/A, and upload your file again."
private const val FRENCH_CELL_ERROR_MESSAGE = "Nous n’avons pas pu lire la valeur de la cellule C5."

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkUploaderDocumentClassifierTest {

    private val transactor = mockk<Transactor>()
    private val linesheetMapperService = mockk<LinesheetMapperService>()
    private val documentSheetLoader = mockk<DocumentSheetLoader>()

    private val brandToken = Token.generate<BRAND>()
    private val documentToken = Token.generate<DOCUMENT>()
    private val localeKey = LocaleKey.ENGLISH

    private val classifier = buildClassifier(llmBulkUploadAndActionsEnabled = false)

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `reads stored formula results only when LLM bulk upload is enabled for the brand`(enabled: Boolean) {
        every { documentSheetLoader.load(documentToken, localeKey, BULK_UPLOADER, enabled) } returns
            mockk<LoadedProductSheet.Success>()

        val result = buildClassifier(llmBulkUploadAndActionsEnabled = enabled)
            .classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result.single().classification).isEqualTo(BulkUploadDocumentClassification.FAIRE_TEMPLATE)
    }

    @Test
    fun `classifies as FAIRE_TEMPLATE when loader returns Success`() {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns mockk<LoadedProductSheet.Success>()

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).hasSize(1)
        assertThat(result.first().classification).isEqualTo(BulkUploadDocumentClassification.FAIRE_TEMPLATE)
        assertThat(result.first().errorMessage).isNull()
    }

    @Test
    fun `classifies as USER_TEMPLATE when loader returns ReadFailure`() {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns LoadedProductSheet.ReadFailure

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).hasSize(1)
        assertThat(result.first().classification).isEqualTo(BulkUploadDocumentClassification.USER_TEMPLATE)
        assertThat(result.first().errorMessage).isNull()
    }

    @Test
    fun `classifies as ERROR when loader returns MissingDocument`() {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns LoadedProductSheet.MissingDocument

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).hasSize(1)
        assertThat(result.first().classification).isEqualTo(BulkUploadDocumentClassification.ERROR)
        assertThat(result.first().errorMessage).isNull()
    }

    @Test
    fun `classifies as USER_TEMPLATE when loader returns NotAFaireTemplate and no mapper match`() {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns
            LoadedProductSheet.NotAFaireTemplate(NotAFaireTemplateReason.MISSING_PRODUCTS_SHEET)
        every { transactor.callReplicaReadOnly<CurrencyUnit>(any()) } returns CurrencyUnit.USD
        every { linesheetMapperService.matchConfig(any(), any(), any(), any()) } returns null

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).hasSize(1)
        assertThat(result.first().classification).isEqualTo(BulkUploadDocumentClassification.USER_TEMPLATE)
    }

    @ParameterizedTest
    @EnumSource(NotAFaireTemplateReason::class, mode = EnumSource.Mode.EXCLUDE, names = ["SHEET_ERROR"])
    fun `returns no error message when loader returns NotAFaireTemplate for a reason other than SHEET_ERROR`(
        reason: NotAFaireTemplateReason,
    ) {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns
            LoadedProductSheet.NotAFaireTemplate(reason = reason, validationErrorMessage = "Expected sheet \"Products\"")
        every { transactor.callReplicaReadOnly<CurrencyUnit>(any()) } returns CurrencyUnit.USD
        every { linesheetMapperService.matchConfig(any(), any(), any(), any()) } returns null

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).containsExactly(
            DocumentClassification(
                documentToken = documentToken.id,
                classification = BulkUploadDocumentClassification.USER_TEMPLATE,
            ),
        )
    }

    @Test
    fun `classifies as USER_TEMPLATE with the cell error message when loader returns SHEET_ERROR and no mapper match`() {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns sheetError(
            localizedErrorMessage = ENGLISH_CELL_ERROR_MESSAGE,
        )
        every { transactor.callReplicaReadOnly<CurrencyUnit>(any()) } returns CurrencyUnit.USD
        every { linesheetMapperService.matchConfig(any(), any(), any(), any()) } returns null

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).containsExactly(
            DocumentClassification(
                documentToken = documentToken.id,
                classification = BulkUploadDocumentClassification.USER_TEMPLATE,
                errorMessage = ENGLISH_CELL_ERROR_MESSAGE,
            ),
        )
    }

    @Test
    fun `returns the localized cell error message when loader returns SHEET_ERROR for a non-English requester`() {
        every { documentSheetLoader.load(any(), LocaleKey.FRENCH, any(), any()) } returns sheetError(
            localizedErrorMessage = FRENCH_CELL_ERROR_MESSAGE,
        )
        every { transactor.callReplicaReadOnly<CurrencyUnit>(any()) } returns CurrencyUnit.EUR
        every { linesheetMapperService.matchConfig(LocaleKey.FRENCH, any(), any(), any()) } returns null

        val result = classifier.classifyDocuments(brandToken, LocaleKey.FRENCH, listOf(documentToken))

        assertThat(result).containsExactly(
            DocumentClassification(
                documentToken = documentToken.id,
                classification = BulkUploadDocumentClassification.USER_TEMPLATE,
                errorMessage = FRENCH_CELL_ERROR_MESSAGE,
            ),
        )
    }

    @Test
    fun `keeps the mapper classification and adds the cell error message when loader returns SHEET_ERROR`() {
        every { documentSheetLoader.load(any(), any(), any(), any()) } returns sheetError(
            localizedErrorMessage = ENGLISH_CELL_ERROR_MESSAGE,
        )
        every { transactor.callReplicaReadOnly<CurrencyUnit>(any()) } returns CurrencyUnit.USD
        every { linesheetMapperService.matchConfig(any(), any(), any(), any()) } returns
            (LinesheetConfigType.SHOPIFY_LINESHEET to mockk<MapperConfig>())

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(documentToken))

        assertThat(result).containsExactly(
            DocumentClassification(
                documentToken = documentToken.id,
                classification = BulkUploadDocumentClassification.SHOPIFY_TEMPLATE,
                errorMessage = ENGLISH_CELL_ERROR_MESSAGE,
            ),
        )
    }

    @Test
    fun `classifies multiple documents independently`() {
        val docToken1 = Token.generate<DOCUMENT>()
        val docToken2 = Token.generate<DOCUMENT>()

        every { documentSheetLoader.load(docToken1, any(), any(), any()) } returns mockk<LoadedProductSheet.Success>()
        every { documentSheetLoader.load(docToken2, any(), any(), any()) } returns LoadedProductSheet.MissingDocument

        val result = classifier.classifyDocuments(brandToken, localeKey, listOf(docToken1, docToken2))

        assertThat(result).hasSize(2)
        assertThat(result[0].classification).isEqualTo(BulkUploadDocumentClassification.FAIRE_TEMPLATE)
        assertThat(result[1].classification).isEqualTo(BulkUploadDocumentClassification.ERROR)
    }

    private fun buildClassifier(llmBulkUploadAndActionsEnabled: Boolean): BulkUploaderDocumentClassifier {
        return BulkUploaderDocumentClassifier(
            transactor = transactor,
            linesheetMapperService = linesheetMapperService,
            documentSheetLoader = documentSheetLoader,
            llmBulkUploadAndActionsExperiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(
                brand = brandToken,
                enabled = llmBulkUploadAndActionsEnabled,
            ),
        )
    }

    private fun sheetError(localizedErrorMessage: String): LoadedProductSheet.NotAFaireTemplate =
        LoadedProductSheet.NotAFaireTemplate(
            reason = NotAFaireTemplateReason.SHEET_ERROR,
            validationErrorMessage = ENGLISH_CELL_ERROR_MESSAGE,
            localizedErrorMessage = localizedErrorMessage,
        )
}
