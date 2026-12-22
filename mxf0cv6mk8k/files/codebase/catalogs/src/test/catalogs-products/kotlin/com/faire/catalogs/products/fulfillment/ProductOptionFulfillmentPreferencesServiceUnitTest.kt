package com.faire.catalogs.products.fulfillment

import com.faire.api.isBadRequest
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcode
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentBarcodeQueries
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentPreferencesQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.localization.StringTranslator
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.google.protobuf.faire.FieldMask
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.reflect.KProperty1

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionFulfillmentPreferencesServiceUnitTest {
    private val writeSession = mockk<WriteSession>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val factory = spyk(DbCatalogProductOptionFulfillmentPreferences.Factory())
    private val barcodesFactory = spyk(DbCatalogProductOptionFulfillmentBarcode.Factory())
    private val stringTranslator = mockk<StringTranslator>()

    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    private lateinit var service: ProductOptionFulfillmentPreferencesService

    @BeforeEach
    fun setUp() {
        mockkObject(ProductOptionFulfillmentPreferencesQueries)
        mockkObject(ProductOptionFulfillmentBarcodeQueries)
        mockkObject(ProductOptionQueries)
        every { ProductOptionQueries.findByTokens(any(), any()) } returns listOf()
        every {
            ProductOptionFulfillmentBarcodeQueries.findByOptionTokens(any(), any())
        } returns listOf()
        every {
            ProductOptionFulfillmentBarcodeQueries.findConflictingFulfillmentBarcodesForBrand(
                session = any(),
                brandToken = any(),
                fulfillmentBarcodes = any(),
                productOptionToken = any(),
                maxResults = any(),
            )
        } returns listOf()
        every { transactor.callPrimary<Any>(any(), any()) } answers {
            secondArg<KSessionCall<Any>>()(writeSession)
        }
        every { stringTranslator.get(key = any(), namedFormatArgs = any()) } returns ""
        every { writeSession.save(any()) } answers { firstArg() }
        service = ProductOptionFulfillmentPreferencesService(
            transactor = transactor,
            preferencesFactory = factory,
            barcodesFactory = barcodesFactory,
            stringTranslator = stringTranslator,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductOptionFulfillmentPreferencesQueries)
        unmockkObject(ProductOptionFulfillmentBarcodeQueries)
        unmockkObject(ProductOptionQueries)
    }

    @Test
    fun `does not write when updateMask omits fulfillmentBarcodes`() {
        val dbExisting = mockk<DbCatalogProductOptionFulfillmentPreferences>(relaxed = true) {
            every { this@mockk.productOptionToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.productOptionToken
            every { this@mockk.brandToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.brandToken
        }
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf(dbExisting)
        stubStoredBarcodes("stored_barcode")

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf("ignored_because_mask_omits_it"),
                    updateMask = FieldMask(paths = listOf("some_other_field")),
                ),
            ),
        )

        verify(exactly = 0) { writeSession.update(any<DbCatalogProductOptionFulfillmentPreferences>()) }
        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
    }

    @Test
    fun `drops empty fulfillmentBarcodes entries`() {
        val dbExisting = mockk<DbCatalogProductOptionFulfillmentPreferences>(relaxed = true) {
            every { this@mockk.productOptionToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.productOptionToken
            every { this@mockk.brandToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.brandToken
        }
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf(dbExisting)
        stubStoredBarcodes("stored_barcode")

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf(""),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        verify(exactly = 0) {
            ProductOptionFulfillmentBarcodeQueries.findConflictingFulfillmentBarcodesForBrand(
                session = any(),
                brandToken = any(),
                fulfillmentBarcodes = any(),
                productOptionToken = any(),
                maxResults = any(),
            )
        }
        verify(exactly = 0) { writeSession.update(any<DbCatalogProductOptionFulfillmentPreferences>()) }
        verify(exactly = 1) {
            factory.createOrUpdate(
                session = writeSession,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                existing = dbExisting,
            )
        }
        verifyBarcodesWritten(writeSession, listOf(), fulfillmentPreferences = dbExisting)
    }

    @Test
    fun `does not rewrite barcodes when requested fulfillmentBarcodes equal stored barcodes`() {
        val dbExisting = mockk<DbCatalogProductOptionFulfillmentPreferences>(relaxed = true) {
            every { this@mockk.productOptionToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.productOptionToken
            every { this@mockk.brandToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.brandToken
        }
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf(dbExisting)
        stubStoredBarcodes("StoredBarcode")
        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf("StoredBarcode"),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        verify(exactly = 0) { writeSession.update(any<DbCatalogProductOptionFulfillmentPreferences>()) }
        verify(exactly = 1) {
            factory.createOrUpdate(
                session = writeSession,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                existing = dbExisting,
            )
        }
        verifyBarcodesWritten(writeSession, listOf("StoredBarcode"), fulfillmentPreferences = dbExisting)
    }

    @Test
    fun `allows barcode when only conflicting options are soft-deleted`() {
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()
        every {
            ProductOptionFulfillmentBarcodeQueries.findConflictingFulfillmentBarcodesForBrand(
                session = writeSession,
                brandToken = brandToken,
                fulfillmentBarcodes = listOf("Barc-1"),
                productOptionToken = productOptionToken,
                maxResults = 4,
            )
        } returns listOf()

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf("Barc-1"),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        verify(exactly = 1) {
            factory.createOrUpdate(
                session = writeSession,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                existing = null,
            )
        }
        verifyBarcodesWritten(writeSession, listOf("Barc-1"))
    }

    @Test
    fun `rejects barcodes when conflicting options are not deleted`() {
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()
        every {
            ProductOptionFulfillmentBarcodeQueries.findConflictingFulfillmentBarcodesForBrand(
                session = writeSession,
                brandToken = brandToken,
                fulfillmentBarcodes = listOf("Taken_A", "Free", "Taken_B", "Taken_C"),
                productOptionToken = productOptionToken,
                maxResults = 4,
            )
        } returns listOf("Taken_A", "Taken_B", "Taken_C")

        assertThatThrownBy {
            service.updateFulfillmentPreferences(
                brandToken = brandToken,
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = productOptionToken.id,
                        fulfillmentBarcodes = listOf("Taken_A", "Free", "Taken_B", "Taken_C"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            )
        }.isBadRequest()

        verify(exactly = 1) {
            stringTranslator.get(
                key = "product.fulfillment_preferences.errors.fulfillment_barcode_in_use",
                namedFormatArgs = mapOf("barcode" to "Taken_A, Taken_B, Taken_C", "count" to 3),
            )
        }
        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
    }

    @Test
    fun `rejects barcodes naming only the first three conflicts when there are more`() {
        val barcodes = listOf("Taken_A", "Taken_B", "Taken_C", "Taken_D")
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()
        every {
            ProductOptionFulfillmentBarcodeQueries.findConflictingFulfillmentBarcodesForBrand(
                session = writeSession,
                brandToken = brandToken,
                fulfillmentBarcodes = barcodes,
                productOptionToken = productOptionToken,
                maxResults = 4,
            )
        } returns barcodes

        assertThatThrownBy {
            service.updateFulfillmentPreferences(
                brandToken = brandToken,
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = productOptionToken.id,
                        fulfillmentBarcodes = barcodes,
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            )
        }.isBadRequest()

        verify(exactly = 1) {
            stringTranslator.get(
                key = "product.fulfillment_preferences.errors.fulfillment_barcode_in_use_many",
                namedFormatArgs = mapOf("barcode" to "Taken_A, Taken_B, Taken_C", "count" to 3),
            )
        }
        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
    }

    @Test
    fun `rejects request that names the same option twice`() {
        val barcodeMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
            .build()

        assertThatThrownBy {
            service.updateFulfillmentPreferences(
                brandToken = brandToken,
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = productOptionToken.id,
                        fulfillmentBarcodes = listOf("barcode-1"),
                        updateMask = barcodeMask,
                    ),
                    FulfillmentPreferencesUpdate(
                        productOptionToken = productOptionToken.id,
                        fulfillmentBarcodes = listOf("barcode-2"),
                        updateMask = barcodeMask,
                    ),
                ),
            )
        }.isBadRequest("Duplicate product option token in request: $productOptionToken")

        verify(exactly = 0) { transactor.callPrimary<Any>(any(), any()) }
        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
        verifyBarcodesNotWritten()
    }

    @ParameterizedTest
    @ValueSource(strings = ["(01)10856732007780", "ABC-12_3(X)"])
    fun `accepts barcode with allowed symbols`(barcode: String) {
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf(barcode),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        verify(exactly = 1) {
            factory.createOrUpdate(
                session = writeSession,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                existing = null,
            )
        }
        verifyBarcodesWritten(writeSession, listOf(barcode))
    }

    @ParameterizedTest
    @ValueSource(strings = ["ABC_123!", "ABC 123", "[01]10856732007780"])
    fun `rejects invalid barcode`(barcode: String) {
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()

        assertThatThrownBy {
            service.updateFulfillmentPreferences(
                brandToken = brandToken,
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = productOptionToken.id,
                        fulfillmentBarcodes = listOf(barcode),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            )
        }.isBadRequest()

        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
    }

    @Test
    fun `empty updateMask barcode update writes the barcode`() {
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf("new-barcode"),
                    updateMask = FieldMask(paths = listOf()),
                ),
            ),
        )

        verify(exactly = 1) {
            factory.createOrUpdate(
                session = writeSession,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                existing = null,
            )
        }
        verifyBarcodesWritten(writeSession, listOf("new-barcode"))
    }

    @Test
    fun `barcode-only update writes the barcode`() {
        val dbExisting = mockk<DbCatalogProductOptionFulfillmentPreferences>(relaxed = true) {
            every { this@mockk.productOptionToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.productOptionToken
            every { this@mockk.brandToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.brandToken
        }
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf(dbExisting)
        stubStoredBarcodes("old-barcode")

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = listOf("new-barcode"),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        verifyBarcodesWritten(writeSession, listOf("new-barcode"), fulfillmentPreferences = dbExisting)
    }

    @Test
    fun `rejects more than the maximum number of barcodes for an option`() {
        every {
            stringTranslator.get(
                key = "product.fulfillment_preferences.errors.too_many_fulfillment_barcodes",
                namedFormatArgs = mapOf("maximumBarcodesNumber" to 20),
            )
        } returns "Each option can have up to 20 fulfillment barcodes."

        assertThatThrownBy {
            updateBarcodes(
                fulfillmentBarcodes = (1..21).map { "Barcode-$it" },
                maskFields = listOf(FulfillmentPreferencesUpdate::fulfillmentBarcodes),
            )
        }.isBadRequest("Each option can have up to 20 fulfillment barcodes.")

        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
        verifyBarcodesNotWritten()
    }

    @Test
    fun `allows the maximum number of barcodes for an option`() {
        val barcodes = (1..20).map { "Barcode-$it" }

        updateBarcodes(
            fulfillmentBarcodes = barcodes + barcodes.first(),
            maskFields = listOf(FulfillmentPreferencesUpdate::fulfillmentBarcodes),
        )

        verifyBarcodesWritten(writeSession, barcodes)
    }

    @Test
    fun `allows a barcode at the maximum length`() {
        val barcode = "A".repeat(128)

        updateBarcodes(
            fulfillmentBarcodes = listOf(barcode),
            maskFields = listOf(FulfillmentPreferencesUpdate::fulfillmentBarcodes),
        )

        verifyBarcodesWritten(writeSession, listOf(barcode))
    }

    @Test
    fun `rejects a barcode longer than the maximum length`() {
        every {
            stringTranslator.get(
                key = "product.fulfillment_preferences.errors.fulfillment_barcode_invalid_length",
                namedFormatArgs = mapOf("maximumLengthNumber" to 128),
            )
        } returns "Fulfillment barcode must be 128 characters or fewer."

        assertThatThrownBy {
            updateBarcodes(
                fulfillmentBarcodes = listOf("A".repeat(129)),
                maskFields = listOf(FulfillmentPreferencesUpdate::fulfillmentBarcodes),
            )
        }.isBadRequest("Fulfillment barcode must be 128 characters or fewer.")

        verify(exactly = 0) { factory.createOrUpdate(any(), any(), any(), any()) }
        verifyBarcodesNotWritten()
    }

    @Test
    fun `empty updateMask applies the barcode list`() {
        updateBarcodes(
            fulfillmentBarcodes = listOf("List_A", "List_B"),
            maskFields = listOf(),
        )

        verifyBarcodesWritten(writeSession, listOf("List_A", "List_B"))
    }

    @Test
    fun `barcode list mask with an empty list clears barcodes`() {
        updateBarcodes(
            fulfillmentBarcodes = listOf(),
            maskFields = listOf(FulfillmentPreferencesUpdate::fulfillmentBarcodes),
        )

        verifyBarcodesWritten(writeSession, listOf())
    }

    @Test
    fun `barcode list drops empty and duplicate entries`() {
        updateBarcodes(
            fulfillmentBarcodes = listOf("A", "", "A", "B"),
            maskFields = listOf(FulfillmentPreferencesUpdate::fulfillmentBarcodes),
        )

        verifyBarcodesWritten(writeSession, listOf("A", "B"))
    }

    private fun updateBarcodes(
        fulfillmentBarcodes: List<String>,
        maskFields: List<KProperty1<FulfillmentPreferencesUpdate, *>>,
    ) {
        every {
            ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(writeSession, listOf(productOptionToken))
        } returns listOf()

        service.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentBarcodes = fulfillmentBarcodes,
                    updateMask = FieldMaskBuilder.build(*maskFields.toTypedArray()),
                ),
            ),
        )
    }

    private fun verifyBarcodesNotWritten() {
        verify(exactly = 0) {
            barcodesFactory.createOrUpdate(
                session = any(),
                fulfillmentPreferences = any(),
                fulfillmentBarcodes = any(),
                currentFulfillmentBarcodes = any(),
            )
        }
    }

    private fun verifyBarcodesWritten(
        session: WriteSession,
        fulfillmentBarcodes: List<String>,
        fulfillmentPreferences: DbCatalogProductOptionFulfillmentPreferences? = null,
    ) {
        verify(exactly = 1) {
            barcodesFactory.createOrUpdate(
                session = session,
                fulfillmentPreferences = fulfillmentPreferences ?: match {
                    it.productOptionToken == productOptionToken && it.brandToken == brandToken
                },
                fulfillmentBarcodes = fulfillmentBarcodes,
                currentFulfillmentBarcodes = any(),
            )
        }
    }

    private fun stubStoredBarcodes(vararg barcodes: String) {
        every {
            ProductOptionFulfillmentBarcodeQueries.findByOptionTokens(any(), any())
        } returns barcodes.map { barcode ->
            mockk<DbCatalogProductOptionFulfillmentBarcode> {
                every { this@mockk.productOptionToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.productOptionToken
                every { this@mockk.brandToken } returns this@ProductOptionFulfillmentPreferencesServiceUnitTest.brandToken
                every { fulfillmentBarcode } returns barcode
            }
        }
    }
}
