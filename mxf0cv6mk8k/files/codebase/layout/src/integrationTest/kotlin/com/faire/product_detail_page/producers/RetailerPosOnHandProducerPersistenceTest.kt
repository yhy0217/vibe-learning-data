package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.producers.suggested_orders.RetailerPosOnHand
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.ProductOptionMatchEvent.LinkStatus
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SQUARE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerPosOnHandProducerPersistenceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerPosOnHandProducer: RetailerPosOnHandProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `on-hand is emitted per option for a POS-linked retailer`() {
        val linkedRetailer = retailerWithLinkedPos(posType = SQUARE)
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()
        seedLinkedOnHand(linkedRetailer, firstOptionToken, onHand = 7L)
        seedLinkedOnHand(linkedRetailer, secondOptionToken, onHand = 0L)

        val otherProduct = Token.generate<PRODUCT>()
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = 99L, productToken = otherProduct)

        val otherRetailer = retailerWithLinkedPos()
        seedLinkedOnHand(otherRetailer, Token.generate(), onHand = 99L)

        val retailerPosOnHand = produce(linkedRetailer.sessionData)

        with(retailerPosOnHand!!) {
            assertThat(posType).isEqualTo(SQUARE)
            assertThat(onHandByProductOptionToken).containsOnly(
                entry(firstOptionToken, 7L),
                entry(secondOptionToken, 0L),
            )
        }
    }

    @Test
    fun `no on-hand when the retailer has no POS link`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        testSetupHelper.createRetailer(token = sessionData.retailerToken!!)
        seedOnHand(
            retailerToken = sessionData.retailerToken!!,
            productOptionToken = Token.generate(),
            onHand = 4L,
        )

        assertThat(produce(sessionData)).isNull()
    }

    @Test
    fun `no on-hand when the retailer's POS link is unlinked`() {
        val linkedRetailer = retailerWithLinkedPos(status = RetailerPosLinkEvent.Status.UNLINKED)
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = 4L)

        assertThat(produce(linkedRetailer.sessionData)).isNull()
    }

    @Test
    fun `no on-hand when no linked option has a reported count`() {
        val linkedRetailer = retailerWithLinkedPos()
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = null)
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = 4L, productToken = Token.generate())

        assertThat(produce(linkedRetailer.sessionData)).isNull()
    }

    @Test
    fun `options with a non-LINKED match are omitted`() {
        val linkedRetailer = retailerWithLinkedPos()
        val linkedOptionToken = Token.generate<PRODUCT_OPTION>()
        seedLinkedOnHand(linkedRetailer, linkedOptionToken, onHand = 5L)

        for (linkStatus in listOf(LinkStatus.NOT_LINKED, LinkStatus.ERROR, LinkStatus.IGNORED)) {
            val omittedOptionToken = Token.generate<PRODUCT_OPTION>()
            seedOnHand(linkedRetailer.retailerToken, omittedOptionToken, onHand = 30L)
            seedMatch(linkedRetailer, omittedOptionToken, linkStatus)
        }

        val retailerPosOnHand = produce(linkedRetailer.sessionData)!!

        assertThat(retailerPosOnHand.onHandByProductOptionToken).containsOnly(entry(linkedOptionToken, 5L))
    }

    @Test
    fun `options whose only LINKED match is on a previous link token are omitted`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = testSetupHelper.createRetailer(token = sessionData.retailerToken!!).token
        val previousLink = testSetupHelper.createRetailerPosLink(
            retailerToken = retailerToken,
            posType = SHOPIFY,
            status = RetailerPosLinkEvent.Status.UNLINKED,
        )
        val currentLink = testSetupHelper.createRetailerPosLink(
            retailerToken = retailerToken,
            posType = SQUARE,
            status = RetailerPosLinkEvent.Status.LINKED,
        )
        val linkedRetailer = LinkedPosRetailer(
            sessionData = sessionData,
            retailerToken = retailerToken,
            retailerPosLinkToken = currentLink.token,
        )
        val staleOptionToken = Token.generate<PRODUCT_OPTION>()
        val liveOptionToken = Token.generate<PRODUCT_OPTION>()
        seedOnHand(retailerToken, staleOptionToken, onHand = 30L)
        seedMatch(
            linkedRetailer,
            staleOptionToken,
            LinkStatus.LINKED,
            retailerPosLinkToken = previousLink.token,
        )
        seedLinkedOnHand(linkedRetailer, liveOptionToken, onHand = 5L)

        val retailerPosOnHand = produce(sessionData)!!

        assertThat(retailerPosOnHand.onHandByProductOptionToken).containsOnly(entry(liveOptionToken, 5L))
    }

    @Test
    fun `options with a LINKED match but null inventoryCount are omitted`() {
        val linkedRetailer = retailerWithLinkedPos()
        val reportedOptionToken = Token.generate<PRODUCT_OPTION>()
        seedLinkedOnHand(linkedRetailer, reportedOptionToken, onHand = 2L)
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = null)

        val retailerPosOnHand = produce(linkedRetailer.sessionData)!!

        assertThat(retailerPosOnHand.onHandByProductOptionToken).containsOnly(entry(reportedOptionToken, 2L))
    }

    @Test
    fun `no on-hand when the data-loading toggle is off`() {
        settingsMutator.writeSingleValue(QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727, false)
        val linkedRetailer = retailerWithLinkedPos()
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = 4L)

        assertThat(produce(linkedRetailer.sessionData)).isNull()
    }

    @Test
    fun `no on-hand for a session without a retailer`() {
        val linkedRetailer = retailerWithLinkedPos()
        seedLinkedOnHand(linkedRetailer, Token.generate(), onHand = 4L)

        assertThat(produce(sessionDataProvider.setLoggedOutUser())).isNull()
    }

    private fun produce(sessionData: SessionData): RetailerPosOnHand? {
        return retailerPosOnHandProducer.produces(
            productToken = productToken,
            sessionData = sessionData,
        )
    }

    private fun retailerWithLinkedPos(
        posType: RetailerPosType = SHOPIFY,
        status: RetailerPosLinkEvent.Status = RetailerPosLinkEvent.Status.LINKED,
    ): LinkedPosRetailer {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = testSetupHelper.createRetailer(token = sessionData.retailerToken!!).token
        val link = testSetupHelper.createRetailerPosLink(
            retailerToken = retailerToken,
            posType = posType,
            status = status,
        )
        return LinkedPosRetailer(
            sessionData = sessionData,
            retailerToken = retailerToken,
            retailerPosLinkToken = link.token,
        )
    }

    private fun seedLinkedOnHand(
        linkedRetailer: LinkedPosRetailer,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHand: Long?,
        productToken: Token<PRODUCT> = this.productToken,
    ) {
        seedOnHand(linkedRetailer.retailerToken, productOptionToken, onHand, productToken)
        seedMatch(linkedRetailer, productOptionToken, LinkStatus.LINKED, productToken = productToken)
    }

    private fun seedOnHand(
        retailerToken: Token<RETAILER>,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHand: Long?,
        productToken: Token<PRODUCT> = this.productToken,
    ) {
        testSetupHelper.createRetailerPosProductOptionInventory(
            retailerToken = retailerToken,
            productToken = productToken,
            inventory = onHand,
            productOptionToken = productOptionToken,
        )
    }

    private fun seedMatch(
        linkedRetailer: LinkedPosRetailer,
        productOptionToken: Token<PRODUCT_OPTION>,
        linkStatus: LinkStatus,
        productToken: Token<PRODUCT> = this.productToken,
        retailerPosLinkToken: Token<RETAILER_POS_RETAILER_LINK> = linkedRetailer.retailerPosLinkToken,
    ) {
        testSetupHelper.createRetailerPosProductOptionMatch(
            retailerToken = linkedRetailer.retailerToken,
            retailerPosLinkToken = retailerPosLinkToken,
            productToken = productToken,
            linkStatus = linkStatus,
            productOptionToken = productOptionToken,
        )
    }
}

private data class LinkedPosRetailer(
    val sessionData: SessionData,
    val retailerToken: Token<RETAILER>,
    val retailerPosLinkToken: Token<RETAILER_POS_RETAILER_LINK>,
)
