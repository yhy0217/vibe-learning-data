package com.faire.catalogs.brand.invoices

import com.faire.api.ForbiddenException
import com.faire.catalogs.brand.invoices.BrandInvoiceProductSettings.ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817
import com.faire.catalogs.brand.invoices.metrics.BrandInvoiceBlockedDeletionMetric
import com.faire.catalogs.brand.invoices.metrics.BrandInvoiceBlockedDeletionMetric.Labels.LEVEL
import com.faire.catalogs.brand.invoices.metrics.BrandInvoiceBlockedDeletionMetric.Level
import com.faire.catalogs.brand.invoices.service.BrandInvoiceProductChangeValidator
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionOrderabilityData
import com.faire.catalogs.persistence.queries.BrandInvoiceQueries
import com.faire.catalogs.products.service.ProductDeletionException
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.catalogs.settings.PreorderSettings.DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.PREORDERS)
@ExtendWith(TestMetricsExtension::class)
internal class BrandInvoiceProductChangeValidatorTest {

    private val brandToken = Token.generate<BRAND>()
    private val settings: Settings = mockk()
    private lateinit var validator: BrandInvoiceProductChangeValidator
    private lateinit var dbProduct: DbCatalogProduct

    private val session: ReadSession = mockk()
    private val writeSession: WriteSession = mockk()
    private val dbProductOption = mockk<DbCatalogProductOption> {
        every { token } returns Token.generate<PRODUCT_OPTION>()
    }
    private val validatedProductData: ValidatedProductData = mockk(relaxed = true)
    private val updateMask: FieldMaskTree<BrandProductUpdate> = FieldMaskTree.allFields()

    @BeforeEach
    fun setUp() {
        validator = BrandInvoiceProductChangeValidator(settings)
        dbProduct = mockk(relaxed = true)
        every { dbProduct.brandToken } returns brandToken
        every { dbProduct.token } returns Token.generate<PRODUCT>()
        every { dbProductOption.brandToken } returns brandToken
        every { settings.get(brandToken, ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817) } returns false
    }

    @Test
    fun `skips preorder invoice validation when setting is enabled for brand`() {
        every { settings.get(brandToken, DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610) } returns true
        // Throws if the validation logic body is entered, proving we returned early
        every { dbProduct.getNonDeletedOptions() } throws AssertionError("validation logic should not run")

        assertThatNoException().isThrownBy {
            validator.checkForPreorderChangesWhenProductInBrandInvoiceWithoutOrder(
                session = session,
                validatedProductData = validatedProductData,
                dbProduct = dbProduct,
                updateMask = updateMask,
            )
        }
    }

    @Test
    fun `does not skip preorder invoice validation when setting is disabled for brand`() {
        every { settings.get(brandToken, DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610) } returns false

        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val invoiceToken = Token.generate<BRAND_INVOICE>()

        // DB option is a preorder with a non-null ship window.
        val dbOrderability = mockk<DbCatalogProductOptionOrderabilityData>(relaxed = true) {
            every { isPreorder() } returns true
            // Returns a non-null ShippingWindow; the update has no ship date set, so its
            // getExpectedShippingWindow() returns null — the two differ and the filter passes.
            every { getExpectedShipWindow() } returns mockk()
        }
        val dbProductOption = mockk<DbCatalogProductOption> {
            every { token } returns productOptionToken
            every { orderability } returns dbOrderability
        }
        every { dbProduct.getNonDeletedOptions() } returns listOf(dbProductOption)

        // Update references the same option token; expectedShipDate is unset (null), so
        // getExpectedShippingWindow() returns null — different from the non-null db window.
        val optionUpdate = BrandProductOptionUpdate(token = productOptionToken.toString())
        val validatedOption = ValidatedProductOptionData(
            option = optionUpdate,
            prices = mapOf(),
            globalTradeItemNumber = null,
            updateMask = FieldMaskTree.allFields(),
        )
        val localValidatedProductData = mockk<ValidatedProductData> {
            every { validatedOptions } returns listOf(validatedOption)
        }

        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProductOptions(session, any(), any())
            } returns listOf(invoiceToken)

            assertThatThrownBy {
                validator.checkForPreorderChangesWhenProductInBrandInvoiceWithoutOrder(
                    session = session,
                    validatedProductData = localValidatedProductData,
                    dbProduct = dbProduct,
                    updateMask = updateMask,
                )
            }.isInstanceOf(ForbiddenException::class.java)
                .hasMessageContaining("Product preorder details cannot be changed due to unconfirmed invoice")
        }

        assertNoBlockedDeletionMetricRecorded()
    }

    @Test
    fun `increments blocked deletion metric when deleting a product on a pending brand invoice`() {
        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProduct(session, any(), any())
            } returns listOf(Token.generate<BRAND_INVOICE>())

            assertThatThrownBy {
                validator.checkProductIsNotInBrandInvoiceWithoutOrder(session, dbProduct)
            }.isInstanceOf(ProductDeletionException::class.java)
        }

        assertThatMetric(BrandInvoiceBlockedDeletionMetric)
            .withLabels(LEVEL withValue Level.PRODUCT)
            .hasCountOf(1)
    }

    @Test
    fun `does not record blocked deletion metric when deleting a product not on any pending brand invoice`() {
        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProduct(session, any(), any())
            } returns listOf()

            assertThatNoException().isThrownBy {
                validator.checkProductIsNotInBrandInvoiceWithoutOrder(session, dbProduct)
            }
        }

        assertNoBlockedDeletionMetricRecorded()
    }

    @Test
    fun `increments blocked deletion metric when deleting an option on a pending brand invoice`() {
        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProductOptions(writeSession, any(), any())
            } returns listOf(Token.generate<BRAND_INVOICE>())

            assertThatThrownBy {
                validator.checkProductOptionNotInPendingBrandInvoice(writeSession, dbProductOption)
            }.isInstanceOf(ProductDeletionException::class.java)
        }

        assertThatMetric(BrandInvoiceBlockedDeletionMetric)
            .withLabels(LEVEL withValue Level.PRODUCT_OPTION)
            .hasCountOf(1)
    }

    @Test
    fun `does not record blocked deletion metric when deleting an option not on any pending brand invoice`() {
        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProductOptions(writeSession, any(), any())
            } returns listOf()

            assertThatNoException().isThrownBy {
                validator.checkProductOptionNotInPendingBrandInvoice(writeSession, dbProductOption)
            }
        }

        assertNoBlockedDeletionMetricRecorded()
    }

    @Test
    fun `skips product deletion validation when deletion toggle is enabled for brand`() {
        every { settings.get(brandToken, ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817) } returns true

        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProduct(session, any(), any())
            } throws AssertionError("validation logic should not run")

            assertThatNoException().isThrownBy {
                validator.checkProductIsNotInBrandInvoiceWithoutOrder(session, dbProduct)
            }
        }

        assertNoBlockedDeletionMetricRecorded()
    }

    @Test
    fun `skips product option deletion validation when deletion toggle is enabled for brand`() {
        every { settings.get(brandToken, ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817) } returns true

        mockkObject(BrandInvoiceQueries) {
            every {
                BrandInvoiceQueries.getPendingBrandInvoicesContainingProductOptions(writeSession, any(), any())
            } throws AssertionError("validation logic should not run")

            assertThatNoException().isThrownBy {
                validator.checkProductOptionNotInPendingBrandInvoice(writeSession, dbProductOption)
            }
        }

        assertNoBlockedDeletionMetricRecorded()
    }

    private fun assertNoBlockedDeletionMetricRecorded() {
        assertThatMetric(BrandInvoiceBlockedDeletionMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }
}
