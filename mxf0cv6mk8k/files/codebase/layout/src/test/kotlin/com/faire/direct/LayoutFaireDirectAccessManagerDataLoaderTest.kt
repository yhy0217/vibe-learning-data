package com.faire.direct

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.BrandCustomerViewService
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrand
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_DIRECT)
internal class LayoutFaireDirectAccessManagerDataLoaderTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val brandCustomerViewService = mockk<BrandCustomerViewService>()

    private lateinit var dataLoader: LayoutFaireDirectAccessManagerDataLoader

    @BeforeEach
    fun setUp() {
        dataLoader = LayoutFaireDirectAccessManagerDataLoader(
            transactor = transactor,
            brandCustomerViewService = brandCustomerViewService,
        )
        mockkObject(BrandQueries)
        every {
            transactor.callReplicaReadOnly<FaireDirectAccessManager.BrandFaireDirectData>(any())
        } answers {
            val block = firstArg<(ReadSession) -> FaireDirectAccessManager.BrandFaireDirectData>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandQueries)
    }

    @Test
    fun `getBrandFaireDirectData returns forceEnableFaireDirect and createdAt from replicated DbBrand`() {
        val brandToken = Token.generate<BRAND>()
        val createdAt = DateTime(2020, 1, 1, 0, 0)
        val dbBrand = mockk<DbBrand> {
            every { forceEnableFaireDirect } returns true
            every { sourceCreatedAt } returns createdAt
        }
        every { BrandQueries.findByToken(session, brandToken) } returns dbBrand

        val result = dataLoader.getBrandFaireDirectData(brandToken)

        assertThat(result).isEqualTo(
            FaireDirectAccessManager.BrandFaireDirectData(
                forceEnableFaireDirect = true,
                createdAt = createdAt.millis,
            ),
        )
    }

    @Test
    fun `hasFaireDirectContactsInvited delegates to BrandCustomerViewService`() {
        val brandToken = Token.generate<BRAND>()
        every {
            brandCustomerViewService.hasCustomersByBrandCustomerView(
                brandToken = brandToken,
                brandCustomerViewQuery = any(),
            )
        } returns true

        assertThat(dataLoader.hasFaireDirectContactsInvited(brandToken)).isTrue()
    }
}
