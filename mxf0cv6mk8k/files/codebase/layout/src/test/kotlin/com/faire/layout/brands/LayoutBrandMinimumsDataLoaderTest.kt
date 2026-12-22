package com.faire.layout.brands

import com.faire.brand.crm.BrandCustomerSourceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.email.EmailAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandCustomerQueries
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_CORE)
internal class LayoutBrandMinimumsDataLoaderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val ownerToken = Token.generate<USER>()
    private val session = mockk<ReadSession>()
    private val transactor = mockk<Transactor>()
    private val loader = LayoutBrandMinimumsDataLoader(transactor)

    @BeforeEach
    fun setUp() {
        mockkObject(RetailerQueries, LayoutUserQueries, BrandCustomerQueries)
        every { transactor.callPrimaryReadOnly<List<Token<BRAND>>>(any(), any()) } answers {
            secondArg<(ReadSession) -> List<Token<BRAND>>>()(session)
        }
        every { RetailerQueries.getOwnerUserToken(session, retailerToken) } returns ownerToken
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(RetailerQueries, LayoutUserQueries, BrandCustomerQueries)
    }

    @ParameterizedTest
    @ValueSource(strings = ["owner@example.com", "employee@faire.com", "Owner+Shop@Example.com"])
    fun `looks up uploaded accounts using the unmodified owner address`(email: String) {
        val brand = Token.generate<BRAND>()
        every { LayoutUserQueries.findEmailAddressByUserToken(session, ownerToken) } returns EmailAddress(email)
        every {
            BrandCustomerQueries.findAccountBrandTokensByEmailAddressAndSources(
                session,
                email,
                BrandCustomerSourceInfo.explicitlyUploadedByBrandSources,
            )
        } returns listOf(brand)

        assertThat(loader.loadBrandsWhoUploadedRetailerAsAccount(retailerToken)).containsExactly(brand)
    }

    @Test
    fun `returns no accounts when the owner email is unavailable`() {
        every { LayoutUserQueries.findEmailAddressByUserToken(session, ownerToken) } returns null

        assertThat(loader.loadBrandsWhoUploadedRetailerAsAccount(retailerToken)).isEmpty()
    }
}
