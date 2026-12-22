package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistoryActorBuilder
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireAutomatedUpdateSource
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.BRAND_INVOICE
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.BRAND_MCP
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.CATALOG_CONNECT
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.EXTERNAL_API
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.FULFILLED_BY_FAIRE
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.ORDER_MANAGEMENT
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.PRODUCT_MANAGEMENT_SYSTEM_OPERATION
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.SHOPIFY
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.SHOP_CURRENCY_CHANGE
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.UNLISTED_PRODUCTS
import com.faire.proto.data.FaireUser
import com.faire.proto.data.Product
import com.faire.proto.data.ProductChangeHistoryActor
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.User
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryActorBuilderTest {
    private val transactor = mockk<Transactor>()
    private val stringTranslator = mockk<StringTranslator>()
    private val builder = ProductChangeHistoryActorBuilder(transactor, stringTranslator)

    @BeforeEach
    fun setUp() {
        every { transactor.callPrimaryReadOnly<User.Type?>(any(), any()) } returns User.Type.BRAND_USER
    }

    @AfterEach
    fun tearDown() {
        // Clear the expected error messages after each test to avoid error log contamination between tests
        TestErrorAppender.removeMessagesContaining("Unsupported change source")
        TestErrorAppender.removeMessagesContaining("No actor found for entry")
        TestErrorAppender.removeMessagesContaining("Unexpected user type")
    }

    @Test
    fun `builds user actor when changeUserToken is present for regular user`() {
        val userToken = Token.generate<USER>()
        val entry = createEntry(changeUserToken = userToken)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(user).isNotNull()
            assertThat(user!!.userToken).isEqualTo(userToken.id)
            assertThat(faireAutomatedUpdateSource).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds API partner actor when changeApiPartnerToken is present`() {
        val apiPartnerToken = Token.generate<API_PARTNER>()

        val entry = createEntry(changeApiPartnerToken = apiPartnerToken)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(apiPartnerReference).isNotNull()
            assertThat(apiPartnerReference!!.token).isEqualTo(apiPartnerToken.id)
            assertThat(user).isNull()
            assertThat(faireAutomatedUpdateSource).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `falls back to the API partner actor when the change user has an unsupported type`() {
        every { transactor.callPrimaryReadOnly<User.Type?>(any(), any()) } returns User.Type.SERVICE_ACCOUNT
        val apiPartnerToken = Token.generate<API_PARTNER>()
        val entry = createEntry(
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = apiPartnerToken,
        )

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(apiPartnerReference).isNotNull()
            assertThat(apiPartnerReference!!.token).isEqualTo(apiPartnerToken.id)
            assertThat(user).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds SHOPIFY automated source for BRAND_PORTAL_IMPORT_FROM_SHOPIFY`() {
        val shopifyDisplayName = "Shopify"
        every { stringTranslator.get("product_change_history.automated_update_source.shopify") } returns shopifyDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(SHOPIFY)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(shopifyDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Shop Currency Change automated source for BRAND_SHOP_CURRENCY_CHANGED`() {
        val shopCurrencyChangeDisplayName = "Shop Currency Changed"
        every {
            stringTranslator.get("product_change_history.automated_update_source.shop_currency_change")
        } returns shopCurrencyChangeDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.BRAND_SHOP_CURRENCY_CHANGED)
        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(SHOP_CURRENCY_CHANGE)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(shopCurrencyChangeDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Catalog Connect automated source for WEB_BRIDGE_ONBOARDING`() {
        val catalogConnectDisplayName = "Catalog Connect"
        every {
            stringTranslator.get("product_change_history.automated_update_source.catalog_connect")
        } returns catalogConnectDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.WEB_BRIDGE_ONBOARDING)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(CATALOG_CONNECT)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(catalogConnectDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Faire System automated source for PRODUCT_MANAGEMENT_SYSTEM_OPERATION`() {
        val faireSystemDisplayName = "Faire System"
        every {
            stringTranslator.get("product_change_history.automated_update_source.product_management_system_operation")
        } returns faireSystemDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.PRODUCT_MANAGEMENT_SYSTEM_OPERATIONS)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(PRODUCT_MANAGEMENT_SYSTEM_OPERATION)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(faireSystemDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Shopify automated source for SHOPIFY_INTEGRATION_BACKFILL`() {
        val displayName = "Shopify Integration Backfill"
        every {
            stringTranslator.get("product_change_history.automated_update_source.shopify_integration_backfill")
        } returns displayName

        val entry = createEntry(changeSource = Product.CreatedWith.SHOPIFY_INTEGRATION_BACKFILL)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(SHOPIFY)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(displayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Fulfilled by Faire automated source for FULFILLED_BY_FAIRE`() {
        val fulfilledByFaireDisplayName = "Fulfilled by Faire"
        every {
            stringTranslator.get("product_change_history.automated_update_source.fulfilled_by_faire")
        } returns fulfilledByFaireDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.FULFILLED_BY_FAIRE)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(FULFILLED_BY_FAIRE)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(fulfilledByFaireDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Catalog Connect automated source for WEB_BRIDGE_SINGLE_SCRAPE`() {
        val catalogConnectDisplayName = "Catalog Connect"
        every {
            stringTranslator.get("product_change_history.automated_update_source.catalog_connect")
        } returns catalogConnectDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.WEB_BRIDGE_SINGLE_SCRAPE)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(CATALOG_CONNECT)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(catalogConnectDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Order Management automated source for ORDER_MANAGEMENT`() {
        val orderManagementDisplayName = "Order Management"
        every {
            stringTranslator.get("product_change_history.automated_update_source.order_management")
        } returns orderManagementDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.ORDER_MANAGEMENT)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(ORDER_MANAGEMENT)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(orderManagementDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Order Management automated source for EXTERNAL_API`() {
        val externalApiDisplayName = "External Integration"
        every {
            stringTranslator.get("product_change_history.automated_update_source.external_api")
        } returns externalApiDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.EXTERNAL_API)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(EXTERNAL_API)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(externalApiDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Order Management automated source for EXTERNAL_API_V2`() {
        val externalApiDisplayName = "External Integration"
        every {
            stringTranslator.get("product_change_history.automated_update_source.external_api")
        } returns externalApiDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.EXTERNAL_API_V2)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(EXTERNAL_API)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(externalApiDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Brand MCP automated source for BRAND_MCP`() {
        val brandMcpDisplayName = "Brand MCP"
        every {
            stringTranslator.get("product_change_history.automated_update_source.brand_mcp")
        } returns brandMcpDisplayName

        val actor = builder.buildActor(createEntry(changeSource = Product.CreatedWith.BRAND_MCP))

        assertThat(actor).isEqualTo(
            ProductChangeHistoryActor(
                faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                    type = BRAND_MCP,
                    displayName = brandMcpDisplayName,
                ),
            ),
        )
    }

    @Test
    fun `builds Brand Invoice automated source for BRAND_INVOICE`() {
        val brandInvoiceDisplayName = "Brand Invoice"
        every {
            stringTranslator.get("product_change_history.automated_update_source.brand_invoice")
        } returns brandInvoiceDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.BRAND_INVOICE)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(BRAND_INVOICE)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(brandInvoiceDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `builds Unlisted Products automated source for UNLISTED_PRODUCTS`() {
        val unlistedProductsDisplayName = "Unlisted Products"
        every {
            stringTranslator.get("product_change_history.automated_update_source.unlisted_products")
        } returns unlistedProductsDisplayName

        val entry = createEntry(changeSource = Product.CreatedWith.UNLISTED_PRODUCTS)

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireAutomatedUpdateSource).isNotNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(UNLISTED_PRODUCTS)
            assertThat(faireAutomatedUpdateSource!!.displayName).isEqualTo(unlistedProductsDisplayName)
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireUser).isNull()
        }
    }

    @Test
    fun `returns null actor for unsupported change source`() {
        val entry = createEntry(
            changeUserToken = null,
            changeApiPartnerToken = null,
            changeSource = Product.CreatedWith.CREATED_WITH_UNKNOWN,
        )

        assertThat(builder.buildActor(entry)).isNull()
    }

    @Test
    fun `returns null actor when all fields are null`() {
        val entry = createEntry(
            changeUserToken = null,
            changeApiPartnerToken = null,
            changeSource = null,
        )

        assertThat(builder.buildActor(entry)).isNull()
    }

    @Test
    fun `prioritizes user token over API partner token`() {
        val userToken = Token.generate<USER>()
        val apiPartnerToken = Token.generate<API_PARTNER>()
        val entry = createEntry(
            changeUserToken = userToken,
            changeApiPartnerToken = apiPartnerToken,
        )

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(user).isNotNull()
            assertThat(user!!.userToken).isEqualTo(userToken.id)
            assertThat(apiPartnerReference).isNull()
        }
    }

    @Test
    fun `prioritizes user token over change source`() {
        val userToken = Token.generate<USER>()
        val entry = createEntry(
            changeUserToken = userToken,
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
        )

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(user).isNotNull()
            assertThat(user!!.userToken).isEqualTo(userToken.id)
            assertThat(faireAutomatedUpdateSource).isNull()
        }
    }

    @Test
    fun `prioritizes API partner token over change source`() {
        val apiPartnerToken = Token.generate<API_PARTNER>()

        val entry = createEntry(
            changeApiPartnerToken = apiPartnerToken,
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
        )

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(apiPartnerReference).isNotNull()
            assertThat(apiPartnerReference!!.token).isEqualTo(apiPartnerToken.id)
            assertThat(faireAutomatedUpdateSource).isNull()
        }
    }

    @Test
    fun `builds faire user actor when user is ADMIN`() {
        val userToken = Token.generate<USER>()
        val entry = createEntry(changeUserToken = userToken)

        every { transactor.callPrimaryReadOnly<User.Type?>(any(), any()) } returns User.Type.ADMIN

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireUser).isNotNull()
            assertThat(faireUser!!.type).isEqualTo(FaireUser.UserType.ADMIN)
            assertThat(user).isNull()
            assertThat(faireAutomatedUpdateSource).isNull()
            assertThat(apiPartnerReference).isNull()
        }
    }

    @Test
    fun `builds faire user actor when user is EDITOR`() {
        val userToken = Token.generate<USER>()
        val entry = createEntry(changeUserToken = userToken)

        every { transactor.callPrimaryReadOnly<User.Type?>(any(), any()) } returns User.Type.EDITOR

        val actor = builder.buildActor(entry)
        assertThat(actor).isNotNull()
        with(actor!!) {
            assertThat(faireUser).isNotNull()
            assertThat(faireUser!!.type).isEqualTo(FaireUser.UserType.ADMIN)
            assertThat(user).isNull()
            assertThat(faireAutomatedUpdateSource).isNull()
            assertThat(apiPartnerReference).isNull()
        }
    }

    @Test
    fun `return null actor when user not found in database`() {
        val userToken = Token.generate<USER>()
        val entry = createEntry(changeUserToken = userToken)

        every { transactor.callPrimaryReadOnly<User.Type?>(any(), any()) } returns null

        val actor = builder.buildActor(entry)
        assertThat(actor).isNull()
    }

    @Test
    fun `returns null actor for unexpected user type`() {
        val userToken = Token.generate<USER>()
        val entry = createEntry(changeUserToken = userToken)

        every { transactor.callPrimaryReadOnly<User.Type?>(any(), any()) } returns User.Type.USER

        val actor = builder.buildActor(entry)
        assertThat(actor).isNull()
    }

    @Test
    fun `every expected CreatedWith enum value has a translated actor`() {
        // Mock all string translator calls to return non-null values
        every { stringTranslator.get(any()) } returns "Mocked Display Name"

        val allCreatedWithValues = Product.CreatedWith.entries
        val unsupportedValues = setOf(Product.CreatedWith.CREATED_WITH_UNKNOWN, Product.CreatedWith.PRICING_PARITY_REFERENCE_PRICES_APPLIED, Product.CreatedWith.PURCHASE_ORDER)

        for (changeSource in allCreatedWithValues) {
            val entry = createEntry(
                changeUserToken = null,
                changeApiPartnerToken = null,
                changeSource = changeSource,
            )
            val actor = builder.buildActor(entry)
            if (changeSource in unsupportedValues) {
                assertThat(actor).isNull()
            } else {
                assertThat(actor).isNotNull()
            }
        }
    }

    private fun createEntry(
        changeUserToken: Token<USER>? = null,
        changeApiPartnerToken: Token<API_PARTNER>? = null,
        changeSource: Product.CreatedWith? = null,
    ): ProductChangeHistoryEntryData {
        return ProductChangeHistoryEntryData(
            versionId = "abcde",
            fieldName = "test_field",
            fieldType = ProductFieldChange.FieldType.LIFECYCLE_STATE,
            entityIdentifier = "123",
            beforeValue = "old",
            afterValue = "new",
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            productOptionToken = null,
            productOptionName = null,
            changeSource = changeSource,
            changeUserToken = changeUserToken,
            changeApiPartnerToken = changeApiPartnerToken,
            changedAt = DateTime(2024, 1, 1, 0, 0),
            inventoryLocation = null,
        )
    }
}
