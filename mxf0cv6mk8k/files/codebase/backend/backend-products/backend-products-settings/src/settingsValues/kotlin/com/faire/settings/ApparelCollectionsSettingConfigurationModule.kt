package com.faire.settings

import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.product.ApparelCollectionsSetting
import com.faire.product.ApparelCollectionsSetting.ALLOW_LIST_BRANDS_PRODUCT_BASED_COLLECTION_CAROUSEL
import com.faire.product.ApparelCollectionsSetting.APPAREL_COLLECTIONS_MAX_PUBLISHED_COLLECTIONS
import com.faire.product.ApparelCollectionsSetting.APPAREL_COLLECTION_SPOTLIGHT_EMAIL_MAX_RETAILERS_PER_BRAND
import com.faire.product.ApparelCollectionsSetting.BRAND_SPOTLIGHT_PRIOR_NOTIFICATION_CHUNK_SIZE
import com.faire.product.ApparelCollectionsSetting.FIND_BRANDS_WITH_NEW_COLLECTIONS_BATCH_SIZE
import com.faire.product.ApparelCollectionsSetting.MIN_PRODUCTS_IN_PRODUCT_BASED_COLLECTION
import com.faire.product.ApparelCollectionsSetting.PICK_BEST_BRAND_WITH_NEW_COLLECTION_FOR_RETAILER_MAP_SIZE
import com.faire.settings.configuration.SettingConfigurationModule

internal object ApparelCollectionsSettingConfigurationModule : SettingConfigurationModule(ApparelCollectionsSetting) {
    override fun configureValues() {
        setting(ALLOW_LIST_BRANDS_PRODUCT_BASED_COLLECTION_CAROUSEL) {
            staging {
                val stagingAllowListBrands = listOf(
                    "b_sjmkq4zgrd",
                    "b_ths5qhey4h",
                    "b_s8aypv3z84",
                    "b_7em7s9sb36",
                )
                singleValue {
                    stagingAllowListBrands.mapToSet { it.toToken() }
                }
            }
            production {
                val productionAllowListBrands = listOf(
                    "b_8iq1dyryft",
                    "b_zo5stfz2sv",
                    "b_3sjdebme6j",
                    "b_9rhf8n0tap",
                    "b_40gau4dz8q",
                    "b_ch6edloc3a",
                    "b_51rdlopemv",
                    "b_cvxyzayi6z",
                    "b_357aiy2qup",
                    "b_1f7p8ul7e0",
                    "b_4o95d3k7hq",
                    "b_d2ypdntnkc",
                    "b_325boq639x",
                    "b_m2hb64cu7p",
                    "b_2gph1pzlkm",
                    "b_4a9f13c0",
                    "b_684trlr91d",
                    "b_erzn1vu6m1",
                    "b_pxuqxqexwb",
                    "b_2yfoe3nc8k",
                    "b_9jahnn1skn",
                    "b_1awjdnhk9h",
                    "b_dkyvdedxfi",
                    "b_aqacx2hcnt",
                    "b_5y4w554o2j",
                    "b_pa7rdju5ft",
                )
                singleValue { productionAllowListBrands.mapToSet { it.toToken() } }
            }
        }

        setting(APPAREL_COLLECTIONS_MAX_PUBLISHED_COLLECTIONS) {
            staging { singleValue { 20 } }
            production { singleValue { 20 } }
        }

        setting(APPAREL_COLLECTION_SPOTLIGHT_EMAIL_MAX_RETAILERS_PER_BRAND) {
            staging { singleValue { 100 } }
            production { singleValue { 100 } }
        }

        setting(MIN_PRODUCTS_IN_PRODUCT_BASED_COLLECTION) {
            staging { singleValue { 3 } }
            production { singleValue { 3 } }
        }

        setting(PICK_BEST_BRAND_WITH_NEW_COLLECTION_FOR_RETAILER_MAP_SIZE) {
            staging { singleValue { 90 } }
            production { singleValue { 90 } }
        }

        setting(FIND_BRANDS_WITH_NEW_COLLECTIONS_BATCH_SIZE) {
            staging { singleValue { 600 } }
            production { singleValue { 2000 } }
        }

        setting(BRAND_SPOTLIGHT_PRIOR_NOTIFICATION_CHUNK_SIZE) {
            staging { singleValue { 500 } }
            production { singleValue { 800 } }
        }
    }
}
