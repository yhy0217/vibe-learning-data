package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

private const val BRAND_NAME = "b_name"
private const val OWNER_FIRST_NAME = "Ada"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutBrandToBrandProducerTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>()
    private val replicaReads = AtomicInteger()

    private val producer = LayoutBrandToBrandProducer(transactor = transactor)

    private val brandToken = Token.generate<BRAND>()
    private val addressToken = Token.generate<ADDRESS>()
    private val ownerUserToken = Token.generate<USER>()
    private val unreplicatedUserToken = Token.generate<USER>()
    private val shipsFromAddress = Address(token = addressToken.id, country = "CAN")

    @BeforeEach
    fun setUp() {
        mockkObject(AddressQueries, LayoutUserQueries)
        every { transactor.callReplicaReadOnly<Any?>(any()) } answers {
            replicaReads.incrementAndGet()
            firstArg<(ReadSession) -> Any?>()(session)
        }
        every { AddressQueries.findAddressProtoOrNull(session, addressToken) } returns shipsFromAddress
        every { LayoutUserQueries.findFirstNameByUserToken(session, ownerUserToken) } returns OWNER_FIRST_NAME
        every { LayoutUserQueries.findFirstNameByUserToken(session, unreplicatedUserToken) } returns null
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(AddressQueries, LayoutUserQueries)
    }

    @Test
    fun `produces converts the replicated brand into the monolith brand proto`() {
        val result = producer.produces(
            LayoutBrand(token = brandToken.id, name = BRAND_NAME, active = true),
        )

        with(result) {
            assertThat(token).isEqualTo(brandToken.id)
            assertThat(name).isEqualTo(BRAND_NAME)
            assertThat(active).isTrue()
            assertThat(shipsFromAddress).isNull()
        }
    }

    @Test
    fun `produces resolves the ships-from address the replicated brand references`() {
        val result = producer.produces(
            LayoutBrand(token = brandToken.id, shipsFromAddressToken = addressToken.id),
        )

        assertThat(result.shipsFromAddress).isEqualTo(shipsFromAddress)
    }

    @Test
    fun `produces resolves the owner's first name from the replicated users table`() {
        val result = producer.produces(
            LayoutBrand(token = brandToken.id, ownerUserToken = ownerUserToken.id),
        )

        with(result) {
            assertThat(ownerFirstName).isEqualTo(OWNER_FIRST_NAME)
            assertThat(ownerUserToken).isEqualTo(this@LayoutBrandToBrandProducerTest.ownerUserToken.id)
        }
    }

    @Test
    fun `produces leaves the owner's first name null when the brand has no owner`() {
        val result = producer.produces(LayoutBrand(token = brandToken.id))

        assertThat(result.ownerFirstName).isNull()
    }

    @Test
    fun `produces leaves the owner's first name null when the owner is not replicated`() {
        val result = producer.produces(
            LayoutBrand(token = brandToken.id, ownerUserToken = unreplicatedUserToken.id),
        )

        assertThat(result.ownerFirstName).isNull()
    }

    @Test
    fun `produces resolves the ships-from address and the owner's first name in one replica read`() {
        val result = producer.produces(
            LayoutBrand(
                token = brandToken.id,
                shipsFromAddressToken = addressToken.id,
                ownerUserToken = ownerUserToken.id,
            ),
        )

        with(result) {
            assertThat(shipsFromAddress).isEqualTo(this@LayoutBrandToBrandProducerTest.shipsFromAddress)
            assertThat(ownerFirstName).isEqualTo(OWNER_FIRST_NAME)
        }
        assertThat(replicaReads.get()).isEqualTo(1)
    }

    @Test
    fun `produces opens no replica read when the brand references neither an address nor an owner`() {
        producer.produces(LayoutBrand(token = brandToken.id))

        assertThat(replicaReads.get()).isEqualTo(0)
    }
}
