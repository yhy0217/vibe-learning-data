package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.serialization.serializers.GsonSerializer
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.gson.GsonModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.google.gson.Gson
import com.google.inject.Guice
import com.google.inject.TypeLiteral
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariantUpsellRankingCacheSerializationTest {
    private val gson: Gson = Guice.createInjector(TestGsonModule).getInstance(Gson::class.java)
    private val serializer = GsonSerializer.Factory(gson).create(
        valueTypeLiteral = object : TypeLiteral<VariantUpsellRanking>() {},
        cacheName = "variant-upsell-rankings",
    )

    @Test
    fun `round trips a ranking with options and prepacks through the cache serializer`() {
        val ranking = VariantUpsellRanking(
            sizeCount = 2,
            showAllSizes = true,
            styles = listOf(
                RankedStyle(
                    score = 9L,
                    options = listOf(
                        RankedOption(token = Token.generate<PRODUCT_OPTION>(), score = 9L),
                        RankedOption(token = Token.generate<PRODUCT_OPTION>(), score = 4L),
                    ),
                ),
                RankedStyle(
                    score = 6L,
                    options = listOf(RankedOption(token = Token.generate<PREPACK>(), score = 6L)),
                ),
            ),
        )

        assertThat(serializer.deserialize(serializer.serialize(ranking))).isEqualTo(ranking)
    }
}

private object TestGsonModule : KAbstractModule() {
    override fun configure() {
        bind<ConfigVars>().toInstance(FakeConfigVars())
        install(object : GsonModule() {
            override fun configureGson() = Unit
        })
    }
}
