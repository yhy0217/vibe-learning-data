package com.faire.catalogs.bulk_products

import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.DataProviderTester
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.localization.LocaleKey
import com.faire.persistence.FakeMysqlModule
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class ProductTypeLegacyNameMapperTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestAmazonS3Module,
            FakeMysqlModule,
            FakeCaffeineProviderModule(),
            FakeAmazonDynamoDbModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bindSet<RedisBackedDataProvider<*, *>> {
                        to<ProductTypeLegacyNameMapper>()
                    }
                }
            },
        )
        .build()

    @Inject
    private lateinit var productTypeRenameMapper: ProductTypeLegacyNameMapper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Before
    fun setup() {
        dataProviderTester.loadFromFileLines<ProductTypeLegacyNameMapper>(
            "Haarband\tde_DE\ttt_cyfvaug2al",
            "Haarband\tnl_NL\ttt_7jomm3g2j3",
            "Expositores de venta minorista\tes_ES\ttt_08fe87c77042",
            "Mantelerías\tes_ES\ttt_4vq305wq3x",
            "Présentoir commerce\tfr_FR\ttt_08fe87c77042",
        )
    }

    @Test
    fun `value can be read from the resource file`() {
        assertThat(productTypeRenameMapper.getTaxonomyTokenOrNull(LocaleKey.SPANISH, "Expositores de venta minorista"))
            .isEqualTo("tt_08fe87c77042".toToken<TAXONOMY_TYPE>())
    }

    @Test
    fun `accents are parsed correctly`() {
        assertThat(productTypeRenameMapper.getTaxonomyTokenOrNull(LocaleKey.SPANISH, "Mantelerías"))
            .isEqualTo("tt_4vq305wq3x".toToken<TAXONOMY_TYPE>())
    }

    @Test
    fun `null is returned if locale is missing`() {
        assertThat(productTypeRenameMapper.getTaxonomyTokenOrNull(LocaleKey.ENGLISH, "Expositores de venta minorista"))
            .isNull()
    }

    @Test
    fun `null is returned if string is missing`() {
        assertThat(productTypeRenameMapper.getTaxonomyTokenOrNull(LocaleKey.SPANISH, "Not a real taxonomy type"))
            .isNull()
    }
}
