package com.faire.catalogs.products

import com.faire.catalogs.brand.invoices.service.BrandInvoiceProductChangeValidator
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.products.service.ProductDeletionException
import com.faire.catalogs.products.service.RealProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.proto.data.ApiError
import com.faire.webserver.exception.ServiceExceptionConverter
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT = 150
private const val BLOCKED_DEBUG_MESSAGE = "product is on an open invoice"

@TagProductArea(ProductArea.PRODUCTS_API)
internal class RealProductLifecycleStateServiceBulkDeleteTest {
    private val session: WriteSession = mockk(relaxed = true)
    private val transactor: Transactor = mockk()
    private val sessionDataProvider: SessionDataProvider = mockk()
    private val brandInvoiceProductChangeValidator: BrandInvoiceProductChangeValidator = mockk(relaxed = true)
    private val serviceExceptionConverter: ServiceExceptionConverter = mockk()

    private val service = RealProductLifecycleStateService(
        transactor = transactor,
        prePackDeactivator = mockk(relaxed = true),
        productValidator = mockk(relaxed = true),
        productSaleStateManager = mockk(relaxed = true),
        productSaleAndOrderabilityRecomputer = mockk(relaxed = true),
        productOrderabilityCountsCalculator = mockk(relaxed = true),
        wireAdapter = mockk(relaxed = true),
        clock = mockk(relaxed = true),
        stringTranslator = mockk(relaxed = true),
        sessionDataProvider = sessionDataProvider,
        stateChangeListener = mockk(relaxed = true),
        brandInvoiceProductChangeValidator = brandInvoiceProductChangeValidator,
        fulfilledByFaireProductOptionDeletionValidator = mockk(relaxed = true),
        productChangeSourceContext = FakeProductChangeSourceContext(),
        serviceExceptionConverter = serviceExceptionConverter,
    )

    @Test
    fun `deleteProductsByToken returns blocked products from every chunk`() {
        val dbProducts = List(PRODUCT_COUNT) {
            val productToken = Token.generate<PRODUCT>()
            mockk<DbCatalogProduct>(relaxed = true) {
                every { token } returns productToken
            }
        }
        val blockedInFirstChunk = dbProducts.first()
        val blockedInLastChunk = dbProducts.last()
        every { transactor.runBulkOnChunkedList<Token<PRODUCT>>(any(), any(), any()) } answers {
            val operation = thirdArg<(WriteSession, List<Token<PRODUCT>>) -> Unit>()
            firstArg<Iterable<Token<PRODUCT>>>().chunked(secondArg()).forEach { operation(session, it) }
        }
        every { sessionDataProvider.get() } returns null
        every { serviceExceptionConverter.toApiError(any()) } returns ApiError(debugMessage = BLOCKED_DEBUG_MESSAGE)
        for (blocked in listOf(blockedInFirstChunk, blockedInLastChunk)) {
            every {
                brandInvoiceProductChangeValidator.checkProductIsNotInBrandInvoiceWithoutOrder(any(), blocked)
            } throws ProductDeletionException(ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES)
        }
        val dbProductsByToken = dbProducts.associateBy { it.token }

        mockkObject(ProductQueries) {
            every { ProductQueries.findByTokens(any(), any()) } answers {
                secondArg<Collection<Token<PRODUCT>>>().map { dbProductsByToken.getValue(it) }
            }

            val failures = service.deleteProductsByToken(
                productTokens = dbProducts.map { it.token },
                productCreationSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )

            assertThat(failures.keys).containsExactlyInAnyOrder(blockedInFirstChunk.token, blockedInLastChunk.token)
        }
    }
}
