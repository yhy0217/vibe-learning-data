package com.faire.layout

import com.faire.layout.BrandSearchCarouselTagSettings.BRAND_SEARCH_CAROUSEL_TAGS
import com.faire.layout.BrandSearchCarouselTagSettings.ENABLE_BRAND_SEARCH_CAROUSEL_COLLECTION_LINK_260910
import com.faire.proto.data.CountryGroup
import com.faire.settings.configuration.SettingConfigurationModule

internal object BrandSearchCarouselTagSettingConfigurationModule :
    SettingConfigurationModule(BrandSearchCarouselTagSettings) {
    override fun configureValues() {
        setting(BRAND_SEARCH_CAROUSEL_TAGS) {
            staging {
                singleValue { mapOf() }
            }
            production {
                segments {
                    audience("NAM") {
                        criteria { countryGroup = CountryGroup.NORTH_AMERICA }
                        directValue { mapOf("b_849n5pbfjm" to "Zenana distributor") }
                    }
                    default {
                        directValue { mapOf() }
                    }
                }
            }
        }

        setting(ENABLE_BRAND_SEARCH_CAROUSEL_COLLECTION_LINK_260910) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
