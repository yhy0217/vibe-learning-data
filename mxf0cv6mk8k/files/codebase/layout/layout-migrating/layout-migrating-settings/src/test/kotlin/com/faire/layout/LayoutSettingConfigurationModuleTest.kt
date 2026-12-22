package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.BRAND_REFINEMENT_PROMO_BANNERS_XP_261215
import com.faire.proto.client.ClientVersion
import com.faire.proto.client.ClientVersionRange
import com.faire.proto.settings.FslSnapshot
import com.faire.settings.configuration.buildFsl
import com.faire.settings.dsl.FslContext
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.INSIDER)
internal class LayoutSettingConfigurationModuleTest {
    @ParameterizedTest
    @EnumSource(value = FslSnapshot.Environment::class, names = ["STAGING", "PRODUCTION"])
    fun `BRAND_REFINEMENT_PROMO_BANNERS_XP_261215 keeps every mobile app off ahead of any other segment`(
        environment: FslSnapshot.Environment,
    ) {
        val configuration = listOf(LayoutSettingConfigurationModule)
            .buildFsl(FslContext.newRootContext(Gson()))
            .getValue(BRAND_REFINEMENT_PROMO_BANNERS_XP_261215)
            .get(environment)

        with(configuration.values.first { it.active != false }) {
            assertThat(directValue).isEqualTo("false")
            assertThat(audienceCriteria!!.clients).containsExactlyInAnyOrder(
                ClientVersionRange(platform = ClientVersion.Platform.IOS),
                ClientVersionRange(platform = ClientVersion.Platform.ANDROID),
            )
        }
    }
}
