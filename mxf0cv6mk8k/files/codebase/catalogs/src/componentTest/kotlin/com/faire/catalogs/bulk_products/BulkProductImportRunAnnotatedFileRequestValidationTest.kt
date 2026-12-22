package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.owned_tokens.SimpleFakeOwnedTokenHandlerServiceModule
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_EXISTS
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.test.FaireTestRule
import com.faire.validation.annotations.EnableInputValidation
import com.faire.validation.interceptor.RealValidationExecutor
import com.faire.validation.interceptor.ValidationExecutor
import com.faire.validation.models.ValidationError
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val MAX_ROW_NUMBERS = 20_000
private const val MAX_ISSUE_CODES = 100

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportRunAnnotatedFileRequestValidationTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            SimpleFakeOwnedTokenHandlerServiceModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<ValidationExecutor>().to<RealValidationExecutor>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var validationExecutor: ValidationExecutor

    @Test
    fun `downloadAnnotatedFile enforces request validation`() {
        val method = BrandBulkProductImportRunsAction::class.java.getDeclaredMethod(
            "downloadAnnotatedFile",
            String::class.java,
            String::class.java,
            BulkProductImportRunAnnotatedFileRequest::class.java,
        )

        assertThat(method.getAnnotation(EnableInputValidation::class.java)).isNotNull()
    }

    @Test
    fun `selection at the limits is valid`() {
        val request = BulkProductImportRunAnnotatedFileRequest(
            rowNumbers = (1..MAX_ROW_NUMBERS).toList(),
            issueCodes = List(MAX_ISSUE_CODES) { ID_NAME_EXISTS },
        )

        assertThat(validationExecutor.validate(request)).isEmpty()
    }

    @Test
    fun `too many row numbers are rejected`() {
        val request = BulkProductImportRunAnnotatedFileRequest(rowNumbers = (1..MAX_ROW_NUMBERS + 1).toList())

        assertThat(validationExecutor.validate(request))
            .containsExactly(ValidationError.TooLong("rowNumbers", MAX_ROW_NUMBERS))
    }

    @Test
    fun `too many issue codes are rejected`() {
        val request = BulkProductImportRunAnnotatedFileRequest(issueCodes = List(MAX_ISSUE_CODES + 1) { ID_NAME_EXISTS })

        assertThat(validationExecutor.validate(request))
            .containsExactly(ValidationError.TooLong("issueCodes", MAX_ISSUE_CODES))
    }
}
