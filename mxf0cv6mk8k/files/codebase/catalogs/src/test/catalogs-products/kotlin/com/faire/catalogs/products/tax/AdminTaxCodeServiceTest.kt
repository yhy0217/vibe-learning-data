package com.faire.catalogs.products.tax

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.products.tax.service.AdminTaxCodeService
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val AVALARA_TAX_CODE = "P0000000"
private const val UPDATED_AVALARA_TAX_CODE = "PC040100"
private const val TAXONOMY_TYPE_NAME = "Electronics"

@TagProductArea(ProductArea.TAXES)
internal class AdminTaxCodeServiceTest {

    private val writeSession = mockk<WriteSession>(relaxed = true)
    private val readSession = mockk<ReadSession>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val taxonomyTypeAvalaraTaxCodeFactory = mockk<DbTaxonomyTypeAvalaraTaxCode.Factory>()
    private val productOptionAvalaraTaxCodeFactory = mockk<DbProductOptionAvalaraTaxCode.Factory>()

    private val taxonomyTypeToken1 = Token.generate<TokenType.TAXONOMY_TYPE>()
    private val productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
    private val productToken = Token.generate<TokenType.PRODUCT>()

    private lateinit var service: AdminTaxCodeService

    @BeforeEach
    fun setUp() {
        mockkObject(TaxonomyTypeQueries, ProductOptionQueries, TaxonomyTypeAvalaraTaxCodeQueries, ProductOptionAvalaraTaxCodeQueries)
        every { transactor.callPrimary<Any>(any(), any()) } answers {
            secondArg<KSessionCall<Any>>()(writeSession)
        }
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            firstArg<(ReadSession) -> Any>()(readSession)
        }
        service = AdminTaxCodeService(
            taxonomyTypeAvalaraTaxCodeFactory = taxonomyTypeAvalaraTaxCodeFactory,
            productOptionAvalaraTaxCodeFactory = productOptionAvalaraTaxCodeFactory,
            transactor = transactor,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(TaxonomyTypeQueries, ProductOptionQueries, TaxonomyTypeAvalaraTaxCodeQueries, ProductOptionAvalaraTaxCodeQueries)
    }

    @Test
    fun `getTaxonomyTypeTaxCodeMappings returns all mappings`() {
        val taxonomyTypeToken2 = Token.generate<TokenType.TAXONOMY_TYPE>()
        val dbTaxonomyType = mockk<DbCatalogTaxonomyType> { every { name } returns TAXONOMY_TYPE_NAME }
        val dbTaxCode1 = mockk<DbTaxonomyTypeAvalaraTaxCode> {
            every { taxonomyTypeToken } returns taxonomyTypeToken1
            every { taxonomyType } returns dbTaxonomyType
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { isRisky } returns false
        }
        val dbTaxCode2 = mockk<DbTaxonomyTypeAvalaraTaxCode> {
            every { taxonomyTypeToken } returns taxonomyTypeToken2
            every { taxonomyType } returns null
            every { avalaraTaxCode } returns UPDATED_AVALARA_TAX_CODE
            every { isRisky } returns true
        }
        every { TaxonomyTypeAvalaraTaxCodeQueries.findAll(readSession) } returns listOf(dbTaxCode1, dbTaxCode2)

        val result = service.getTaxonomyTypeTaxCodeMappings()

        assertThat(result).hasSize(2)
        with(result[0]) {
            assertThat(taxonomyTypeToken).isEqualTo(taxonomyTypeToken1.id)
            assertThat(taxonomyTypeName).isEqualTo(TAXONOMY_TYPE_NAME)
            assertThat(avalaraTaxCode).isEqualTo(AVALARA_TAX_CODE)
            assertThat(isRisky).isFalse()
        }
        with(result[1]) {
            assertThat(taxonomyTypeToken).isEqualTo(taxonomyTypeToken2.id)
            assertThat(avalaraTaxCode).isEqualTo(UPDATED_AVALARA_TAX_CODE)
            assertThat(isRisky).isTrue()
        }
    }

    @Test
    fun `getTaxonomyTypeTaxCodeMappings returns empty list when no mappings exist`() {
        every { TaxonomyTypeAvalaraTaxCodeQueries.findAll(readSession) } returns listOf()

        val result = service.getTaxonomyTypeTaxCodeMappings()

        assertThat(result).isEmpty()
    }

    @Test
    fun `upsertTaxonomyTypeTaxCodeMapping throws when taxonomy type token not found`() {
        every { TaxonomyTypeQueries.getTypeByTokenOrNull(writeSession, taxonomyTypeToken1) } returns null

        assertThatThrownBy {
            service.upsertTaxonomyTypeTaxCodeMapping(taxonomyTypeToken1, AVALARA_TAX_CODE, isRisky = false)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining(taxonomyTypeToken1.id)
    }

    @Test
    fun `upsertTaxonomyTypeTaxCodeMapping creates new mapping when none exists`() {
        val dbTaxonomyType = mockk<DbCatalogTaxonomyType>(relaxed = true) {
            every { token } returns taxonomyTypeToken1
            every { name } returns TAXONOMY_TYPE_NAME
        }
        val newDbTaxCode = mockk<DbTaxonomyTypeAvalaraTaxCode> {
            every { taxonomyTypeToken } returns taxonomyTypeToken1
            every { taxonomyType } returns dbTaxonomyType
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { isRisky } returns false
        }
        every { TaxonomyTypeQueries.getTypeByTokenOrNull(writeSession, taxonomyTypeToken1) } returns dbTaxonomyType
        every { TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(writeSession, taxonomyTypeToken1) } returns null
        every {
            taxonomyTypeAvalaraTaxCodeFactory.create(
                session = writeSession,
                taxonomyTypeToken = taxonomyTypeToken1,
                avalaraTaxCode = AVALARA_TAX_CODE,
                isRisky = false,
            )
        } returns newDbTaxCode

        val result = service.upsertTaxonomyTypeTaxCodeMapping(taxonomyTypeToken1, AVALARA_TAX_CODE, isRisky = false)

        with(result) {
            assertThat(taxonomyTypeToken).isEqualTo(taxonomyTypeToken1.id)
            assertThat(taxonomyTypeName).isEqualTo(TAXONOMY_TYPE_NAME)
            assertThat(avalaraTaxCode).isEqualTo(AVALARA_TAX_CODE)
            assertThat(isRisky).isFalse()
        }
    }

    @Test
    fun `upsertTaxonomyTypeTaxCodeMapping updates existing mapping`() {
        val dbTaxonomyType = mockk<DbCatalogTaxonomyType>(relaxed = true) {
            every { token } returns taxonomyTypeToken1
        }
        val existingDbTaxCode = mockk<DbTaxonomyTypeAvalaraTaxCode>(relaxed = true) {
            every { taxonomyTypeToken } returns taxonomyTypeToken1
            every { taxonomyType } returns null
            every { avalaraTaxCode } returns UPDATED_AVALARA_TAX_CODE
            every { isRisky } returns true
        }
        every { TaxonomyTypeQueries.getTypeByTokenOrNull(writeSession, taxonomyTypeToken1) } returns dbTaxonomyType
        every { TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(writeSession, taxonomyTypeToken1) } returns existingDbTaxCode
        every { writeSession.update(existingDbTaxCode) } returns existingDbTaxCode

        val result = service.upsertTaxonomyTypeTaxCodeMapping(taxonomyTypeToken1, UPDATED_AVALARA_TAX_CODE, isRisky = true)

        with(result) {
            assertThat(avalaraTaxCode).isEqualTo(UPDATED_AVALARA_TAX_CODE)
            assertThat(isRisky).isTrue()
        }
    }

    @Test
    fun `getProductOptionTaxCodeMappings returns mappings by product option token`() {
        val dbTaxCode = mockk<DbProductOptionAvalaraTaxCode> {
            every { productOptionToken } returns this@AdminTaxCodeServiceTest.productOptionToken
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { source } returns "Admin"
        }
        every {
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokens(readSession, listOf(productOptionToken))
        } returns listOf(dbTaxCode)

        val result = service.getProductOptionTaxCodeMappingsByProductOptionToken(productOptionToken)

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(productOptionToken).isEqualTo(this@AdminTaxCodeServiceTest.productOptionToken.id)
            assertThat(avalaraTaxCode).isEqualTo(AVALARA_TAX_CODE)
            assertThat(source).isEqualTo("Admin")
        }
    }

    @Test
    fun `getProductOptionTaxCodeMappings resolves option tokens from product token`() {
        val dbTaxCode = mockk<DbProductOptionAvalaraTaxCode> {
            every { productOptionToken } returns this@AdminTaxCodeServiceTest.productOptionToken
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { source } returns "Admin"
        }
        every {
            ProductOptionQueries.findOptionTokensForProducts(readSession, listOf(productToken))
        } returns mapOf(productToken to setOf(productOptionToken))
        every {
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokens(readSession, listOf(productOptionToken))
        } returns listOf(dbTaxCode)

        val result = service.getProductOptionTaxCodeMappingsByProductToken(productToken)

        assertThat(result).hasSize(1)
        assertThat(result.single().productOptionToken).isEqualTo(productOptionToken.id)
    }

    @Test
    fun `getProductOptionTaxCodeMappings returns empty list when product token has no options`() {
        every {
            ProductOptionQueries.findOptionTokensForProducts(readSession, listOf(productToken))
        } returns mapOf()
        every {
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokens(readSession, listOf())
        } returns listOf()

        val result = service.getProductOptionTaxCodeMappingsByProductToken(productToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `upsertProductOptionTaxCodeMapping creates new mapping when none exists`() {
        val dbProductOption = mockk<DbCatalogProductOption>(relaxed = true) {
            every { token } returns productOptionToken
        }
        val newDbTaxCode = mockk<DbProductOptionAvalaraTaxCode> {
            every { productOptionToken } returns this@AdminTaxCodeServiceTest.productOptionToken
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { source } returns "Admin"
        }
        every { ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(writeSession, productOptionToken) } returns null
        every { ProductOptionQueries.findByTokenOrNull(writeSession, productOptionToken) } returns dbProductOption
        every {
            productOptionAvalaraTaxCodeFactory.create(
                session = writeSession,
                productOptionToken = dbProductOption.token,
                avalaraTaxCode = AVALARA_TAX_CODE,
                source = "Admin",
            )
        } returns newDbTaxCode

        val result = service.upsertProductOptionTaxCodeMappingByProductOptionToken(productOptionToken, AVALARA_TAX_CODE)

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(productOptionToken).isEqualTo(this@AdminTaxCodeServiceTest.productOptionToken.id)
            assertThat(avalaraTaxCode).isEqualTo(AVALARA_TAX_CODE)
        }
    }

    @Test
    fun `upsertProductOptionTaxCodeMapping updates existing mapping`() {
        val existingDbTaxCode = mockk<DbProductOptionAvalaraTaxCode>(relaxed = true) {
            every { productOptionToken } returns this@AdminTaxCodeServiceTest.productOptionToken
            every { avalaraTaxCode } returns UPDATED_AVALARA_TAX_CODE
            every { source } returns "Admin"
        }
        every {
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(writeSession, productOptionToken)
        } returns existingDbTaxCode
        every { writeSession.update(existingDbTaxCode) } returns existingDbTaxCode

        val result = service.upsertProductOptionTaxCodeMappingByProductOptionToken(productOptionToken, UPDATED_AVALARA_TAX_CODE)

        assertThat(result).hasSize(1)
        assertThat(result.single().avalaraTaxCode).isEqualTo(UPDATED_AVALARA_TAX_CODE)
    }

    @Test
    fun `upsertProductOptionTaxCodeMapping skips non-existent product options`() {
        every {
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(writeSession, productOptionToken)
        } returns null
        every { ProductOptionQueries.findByTokenOrNull(writeSession, productOptionToken) } returns null

        val result = service.upsertProductOptionTaxCodeMappingByProductOptionToken(productOptionToken, AVALARA_TAX_CODE)

        assertThat(result).isEmpty()
    }

    @Test
    fun `upsertProductOptionTaxCodeMapping processes all options for a product token`() {
        val productOptionToken2 = Token.generate<TokenType.PRODUCT_OPTION>()
        val dbProductOption1 = mockk<DbCatalogProductOption>(relaxed = true) { every { token } returns productOptionToken }
        val dbProductOption2 = mockk<DbCatalogProductOption>(relaxed = true) { every { token } returns productOptionToken2 }
        val newDbTaxCode1 = mockk<DbProductOptionAvalaraTaxCode> {
            every { productOptionToken } returns this@AdminTaxCodeServiceTest.productOptionToken
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { source } returns "Admin"
        }
        val newDbTaxCode2 = mockk<DbProductOptionAvalaraTaxCode> {
            every { productOptionToken } returns productOptionToken2
            every { avalaraTaxCode } returns AVALARA_TAX_CODE
            every { source } returns "Admin"
        }
        every {
            ProductOptionQueries.findOptionTokensForProducts(readSession, listOf(productToken))
        } returns mapOf(productToken to setOf(productOptionToken, productOptionToken2))
        every { ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(writeSession, productOptionToken) } returns null
        every { ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(writeSession, productOptionToken2) } returns null
        every { ProductOptionQueries.findByTokenOrNull(writeSession, productOptionToken) } returns dbProductOption1
        every { ProductOptionQueries.findByTokenOrNull(writeSession, productOptionToken2) } returns dbProductOption2
        every {
            productOptionAvalaraTaxCodeFactory.create(writeSession, productOptionToken, AVALARA_TAX_CODE, "Admin")
        } returns newDbTaxCode1
        every {
            productOptionAvalaraTaxCodeFactory.create(writeSession, productOptionToken2, AVALARA_TAX_CODE, "Admin")
        } returns newDbTaxCode2

        val result = service.upsertProductOptionTaxCodeMappingByProductToken(productToken, AVALARA_TAX_CODE)

        assertThat(result).hasSize(2)
    }
}
