package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.CatalogsShopPreferencesFetcher
import com.faire.catalogs.persistence.queries.ShopPreferencesQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogShopPreferences
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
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

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CatalogsShopPreferencesFetcherUnitTest {
    private val readSession: ReadSession = mockk()
    private val transactor: Transactor = mockk()
    private val fetcher = CatalogsShopPreferencesFetcher(transactor)

    @BeforeEach
    fun setUp() {
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            firstArg<KReadOnlySessionCall<Any>>().invoke(readSession)
        }
        mockkObject(ShopPreferencesQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ShopPreferencesQueries)
    }

    @Test
    fun `treats a custom product sort that has not been backfilled as off`() {
        val brandToken = Token.generate<BRAND>()
        val dbShopPreferences: DbCatalogShopPreferences = mockk {
            every { useCustomProductSort } returns null
            every { productImageTags } returns null
        }
        every { ShopPreferencesQueries.getShopPreferencesOrNull(readSession, brandToken) } returns dbShopPreferences

        assertThat(fetcher.get(brandToken).useCustomProductSort).isFalse()
    }
}
