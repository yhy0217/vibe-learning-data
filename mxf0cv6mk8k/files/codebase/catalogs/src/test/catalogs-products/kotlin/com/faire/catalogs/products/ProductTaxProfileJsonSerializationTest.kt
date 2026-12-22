package com.faire.catalogs.products

import com.faire.common.ProductTaxProfileData
import com.faire.core.cache.serialization.serializers.GsonSerializer
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.gson.GsonModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.CanadaFullyReduced
import com.faire.proto.data.CanadaSubNationalOverrides
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.proto.data.SubNationalTaxOverride
import com.faire.proto.data.SubNationalTaxOverride.OverrideType.EXEMPT
import com.faire.proto.data.TaxConfiguration
import com.google.gson.Gson
import com.google.inject.Guice
import com.google.inject.TypeLiteral
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Named
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.TAXES)
internal class ProductTaxProfileJsonSerializationTest {
    private val injector = Guice.createInjector(TestGsonModule)
    private val gson: Gson = injector.getInstance(Gson::class.java)
    private val cacheSerializer = injector.getInstance(GsonSerializer.Factory::class.java)
        .create(object : TypeLiteral<ProductTaxProfileData>() {}, "ProductOptionTaxProfileDataCache")

    @ParameterizedTest
    @MethodSource("canadaTreatments")
    fun `tax configuration with canada treatment survives a json round trip`(canada: CanadaTaxTreatment) {
        val taxConfiguration = TaxConfiguration(canada = canada)

        assertThat(gson.fromJson(gson.toJson(taxConfiguration), TaxConfiguration::class.java))
            .isEqualTo(taxConfiguration)
    }

    @ParameterizedTest
    @MethodSource("canadaTreatments")
    fun `cached tax profile with canada treatment survives a json round trip`(canada: CanadaTaxTreatment) {
        val taxProfile = ProductTaxProfileData(
            reducedRates = listOf(),
            countryTaxTreatment = ProductCountryTaxTreatment(canada = canada),
        )

        assertThat(cacheSerializer.deserialize(cacheSerializer.serialize(taxProfile))).isEqualTo(taxProfile)
    }

    companion object {
        @JvmStatic
        fun canadaTreatments(): List<Named<CanadaTaxTreatment>> = listOf(
            Named.of("fully reduced", CanadaTaxTreatment(fullyReduced = CanadaFullyReduced())),
            Named.of("no provinces exempt", CanadaTaxTreatment(subNationalOverrides = CanadaSubNationalOverrides())),
            Named.of(
                "all provinces exempt",
                CanadaTaxTreatment(
                    subNationalOverrides = CanadaSubNationalOverrides(
                        overrides = listOf("BC", "MB", "NB", "NL", "NS", "ON", "PE", "QC", "SK")
                            .associateWith { SubNationalTaxOverride(type = EXEMPT) },
                    ),
                ),
            ),
        )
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
