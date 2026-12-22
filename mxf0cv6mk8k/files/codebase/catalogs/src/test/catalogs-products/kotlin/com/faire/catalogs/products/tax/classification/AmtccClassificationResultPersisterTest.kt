package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultPersister
import com.faire.catalogs.products.tax.classification.service.CategoryValidationOutcome
import com.faire.catalogs.products.tax.classification.service.ProductOptionValidationOutcome
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationResultPersisterTest {

    private val transactor = mockk<Transactor>()
    private val productOptionTaxCodeFactory = mockk<DbProductOptionAvalaraTaxCode.Factory>()
    private val taxonomyTypeTaxCodeFactory = mockk<DbTaxonomyTypeAvalaraTaxCode.Factory>()

    private val persister = AmtccClassificationResultPersister(
        transactor = transactor,
        productOptionTaxCodeFactory = productOptionTaxCodeFactory,
        taxonomyTypeTaxCodeFactory = taxonomyTypeTaxCodeFactory,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ProductOptionQueries)
        mockkObject(ProductOptionAvalaraTaxCodeQueries)
        mockkObject(TaxonomyTypeQueries)
        mockkObject(TaxonomyTypeAvalaraTaxCodeQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductOptionQueries)
        unmockkObject(ProductOptionAvalaraTaxCodeQueries)
        unmockkObject(TaxonomyTypeQueries)
        unmockkObject(TaxonomyTypeAvalaraTaxCodeQueries)
    }

    @Test
    fun `persistProductOptionResults creates new entity when none exists`() {
        val token = "po_abc12345".toToken<PRODUCT_OPTION>()
        val dbTaxCode = mockk<DbProductOptionAvalaraTaxCode>()
        val session = mockk<WriteSession>()

        every { transactor.callPrimary<Unit>(any(), any()) } answers {
            secondArg<(WriteSession) -> Unit>().invoke(session)
        }
        every { session.existsWithToken(DbCatalogProductOption::class.java, token) } returns true
        every { ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, token) } returns null
        every {
            productOptionTaxCodeFactory.create(
                session = session,
                productOptionToken = token,
                avalaraTaxCode = "PF050302",
                source = "AMTCC_MANUAL_CLASSIFICATION",
                batchId = "batch-001",
            )
        } returns dbTaxCode

        val result = persister.persistProductOptionResults(
            validResults = listOf(
                ProductOptionValidationOutcome.Valid(
                    productOptionToken = token,
                    avalaraTaxCode = "PF050302",
                ),
            ),
            batchId = "batch-001",
        )

        assertThat(result.created).isEqualTo(1)
        assertThat(result.updated).isEqualTo(0)
        assertThat(result.skipped).isEqualTo(0)
    }

    @Test
    fun `persistProductOptionResults updates existing entity`() {
        val token = "po_abc12345".toToken<PRODUCT_OPTION>()
        val existing = mockk<DbProductOptionAvalaraTaxCode>(relaxed = true)
        val session = mockk<WriteSession>(relaxed = true)

        every { transactor.callPrimary<Unit>(any(), any()) } answers {
            secondArg<(WriteSession) -> Unit>().invoke(session)
        }
        every { session.existsWithToken(DbCatalogProductOption::class.java, token) } returns true
        every { ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, token) } returns existing

        val result = persister.persistProductOptionResults(
            validResults = listOf(
                ProductOptionValidationOutcome.Valid(
                    productOptionToken = token,
                    avalaraTaxCode = "PF050302",
                ),
            ),
            batchId = "batch-001",
        )

        assertThat(result.created).isEqualTo(0)
        assertThat(result.updated).isEqualTo(1)
        verify { existing.setAvalaraTaxCode("PF050302", "AMTCC_MANUAL_CLASSIFICATION", "batch-001") }
        verify { session.update(existing) }
    }

    @Test
    fun `persistProductOptionResults skips when product option not found`() {
        val token = "po_missing123".toToken<PRODUCT_OPTION>()
        val session = mockk<WriteSession>()

        every { transactor.callPrimary<Unit>(any(), any()) } answers {
            secondArg<(WriteSession) -> Unit>().invoke(session)
        }
        every { session.existsWithToken(DbCatalogProductOption::class.java, token) } returns false

        val result = persister.persistProductOptionResults(
            validResults = listOf(
                ProductOptionValidationOutcome.Valid(
                    productOptionToken = token,
                    avalaraTaxCode = "PF050302",
                ),
            ),
            batchId = "batch-001",
        )

        assertThat(result.created).isEqualTo(0)
        assertThat(result.updated).isEqualTo(0)
        assertThat(result.skipped).isEqualTo(1)
        verify { productOptionTaxCodeFactory wasNot Called }
    }

    @Test
    fun `persistCategoryResults creates new entity when none exists`() {
        val taxonomyTypeToken = "tt_abc12345".toToken<TAXONOMY_TYPE>()
        val dbTaxCode = mockk<DbTaxonomyTypeAvalaraTaxCode>()
        val session = mockk<WriteSession>()

        every { transactor.callPrimary<Unit>(any(), any()) } answers {
            secondArg<(WriteSession) -> Unit>().invoke(session)
        }
        every { TaxonomyTypeQueries.existsNonDeletedWithToken(session, taxonomyTypeToken) } returns true
        every { TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, taxonomyTypeToken) } returns null
        every {
            taxonomyTypeTaxCodeFactory.create(
                session = session,
                taxonomyTypeToken = taxonomyTypeToken,
                avalaraTaxCode = "PC040202",
                isRisky = false,
            )
        } returns dbTaxCode

        val result = persister.persistCategoryResults(
            validResults = listOf(
                CategoryValidationOutcome.Valid(
                    taxonomyTypeToken = taxonomyTypeToken,
                    avalaraTaxCode = "PC040202",
                ),
            ),
            batchId = "batch-001",
        )

        assertThat(result.created).isEqualTo(1)
        assertThat(result.updated).isEqualTo(0)
        assertThat(result.skipped).isEqualTo(0)
    }

    @Test
    fun `persistCategoryResults skips when taxonomy type not found`() {
        val taxonomyTypeToken = "tt_missing123".toToken<TAXONOMY_TYPE>()
        val session = mockk<WriteSession>()

        every { transactor.callPrimary<Unit>(any(), any()) } answers {
            secondArg<(WriteSession) -> Unit>().invoke(session)
        }
        every { TaxonomyTypeQueries.existsNonDeletedWithToken(session, taxonomyTypeToken) } returns false

        val result = persister.persistCategoryResults(
            validResults = listOf(
                CategoryValidationOutcome.Valid(
                    taxonomyTypeToken = taxonomyTypeToken,
                    avalaraTaxCode = "PC040202",
                ),
            ),
            batchId = "batch-001",
        )

        assertThat(result.created).isEqualTo(0)
        assertThat(result.updated).isEqualTo(0)
        assertThat(result.skipped).isEqualTo(1)
        verify { taxonomyTypeTaxCodeFactory wasNot Called }
    }

    @Test
    fun `persistProductOptionResults returns correct counts for empty input`() {
        val result = persister.persistProductOptionResults(
            validResults = listOf(),
            batchId = "batch-001",
        )

        assertThat(result.totalProcessed).isEqualTo(0)
        verify { transactor wasNot Called }
    }

    @Test
    fun `persistCategoryResults returns correct counts for empty input`() {
        val result = persister.persistCategoryResults(
            validResults = listOf(),
            batchId = "batch-001",
        )

        assertThat(result.totalProcessed).isEqualTo(0)
        verify { transactor wasNot Called }
    }
}
