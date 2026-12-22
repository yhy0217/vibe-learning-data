package com.faire.catalogs.products.validation

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.CustomizationTypeLabel
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.FailureReason
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.Labels
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.Outcome
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ProductCustomizationsValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.NoopStringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.CustomizationFieldsSettings.MAX_ACTIVE_CUSTOMIZATION_FIELDS
import com.faire.product.CustomizationFieldsSettings.MAX_CUSTOMIZATION_FIELD_NAME_CHARS
import com.faire.product.CustomizationFieldsSettings.MAX_CUSTOMIZATION_INSTRUCTIONS_CHARS
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICES
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICE_CHARS
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach

@TagProductArea(ProductArea.PRODUCT_EDITOR)
internal abstract class ProductCustomizationsValidatorBaseTest {
    protected val textFieldName = "Monogram"
    protected val listFieldName = "Color"
    protected val imageFieldName = "Logo"
    protected val listOptionBlue = "Blue"
    protected val listOptionRed = "Red"
    protected val fileTypePng = "png"
    protected val fileTypeJpg = "jpg"

    protected val brandToken = Token.generate<BRAND>()
    protected val settings: Settings = mockk(relaxed = true)
    protected val transactor: Transactor = mockk(relaxed = true)
    protected val productFetcher: CatalogProductFetcher = mockk(relaxed = true)
    protected val validator = ProductCustomizationsValidator(
        NoopStringTranslator(),
        settings,
        transactor,
        productFetcher,
    ).testProxy()

    @BeforeEach
    fun setUp() {
        every { settings.get(MAX_ACTIVE_CUSTOMIZATION_FIELDS) } returns 5
        every { settings.get(MAX_CUSTOMIZATION_FIELD_NAME_CHARS) } returns 200
        every { settings.get(MAX_CUSTOMIZATION_INSTRUCTIONS_CHARS) } returns 250
        every { settings.get(MAX_LIST_CUSTOMIZATION_CHOICES) } returns 50
        every { settings.get(MAX_LIST_CUSTOMIZATION_CHOICE_CHARS) } returns 100
        every {
            transactor.callPrimaryReadOnly<Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>(any(), any())
        } answers {
            secondArg<(ReadSession) -> Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>()
                .invoke(mockk(relaxed = true))
        }
    }

    protected fun mockPersistedCustomizationType(
        productToken: Token<PRODUCT>,
        customizationToken: Token<PRODUCT_CUSTOMIZATION>,
        persistedType: CustomizationType,
    ) {
        val dbCustomization = mockk<DbCatalogProductCustomization> {
            every { token } returns customizationToken
            every { type } returns persistedType
        }
        val dbProduct = mockk<DbCatalogProduct> {
            every { getCustomizationsIncludingInactive() } returns listOf(dbCustomization)
        }
        every {
            transactor.callPrimaryReadOnly<Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>(any(), any())
        } answers {
            val readSession = mockk<ReadSession>(relaxed = true)
            every {
                productFetcher.findByTokenForBrand(readSession, productToken, brandToken, false)
            } returns dbProduct
            secondArg<(ReadSession) -> Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>().invoke(readSession)
        }
    }

    protected fun validateAndAssert(
        customizations: List<ProductCustomization>,
        minOrderQuantity: Long?,
        brandToken: String? = null,
        productToken: String? = null,
        assertProvider: (BrandProductUpdateValidationErrors) -> Unit,
    ) {
        val productUpdate = BrandProductUpdate(
            customizations = customizations,
            minOrderQuantity = minOrderQuantity,
            brandToken = brandToken,
            token = productToken,
        )
        val errors = validator.validate(productUpdate, FieldMaskTree.allFields())
        assertProvider(errors)
    }

    protected fun assertOnlyErrorType(
        errors: BrandProductUpdateValidationErrors,
        type: ProductValidationException.Type,
    ) {
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("customizations")
            assertThat(error.type).isEqualTo(type)
        }
    }

    protected fun assertOnlyRecorded(
        outcome: Outcome,
        failureReason: FailureReason,
        customizationType: CustomizationTypeLabel,
        count: Int = 1,
    ) {
        assertRecorded(outcome, failureReason, customizationType, count).recordedNoOtherMetrics()
    }

    protected fun assertRecorded(
        outcome: Outcome,
        failureReason: FailureReason,
        customizationType: CustomizationTypeLabel,
        count: Int = 1,
    ): MetricAssert.CounterAssert<CustomizationProductWriteValidationMetric, Long> =
        assertThatMetric(CustomizationProductWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue outcome,
                Labels.FAILURE_REASON withValue failureReason,
                Labels.CUSTOMIZATION_TYPE withValue customizationType,
            )
            .hasCountOf(count)
}
