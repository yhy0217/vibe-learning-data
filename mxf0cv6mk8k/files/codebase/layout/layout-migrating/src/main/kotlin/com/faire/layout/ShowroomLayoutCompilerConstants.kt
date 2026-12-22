package com.faire.layout

import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.proto.data.Image

/**
 * Constants used by the Showroom Layout Compiler
 */
object ShowroomLayoutCompilerConstants {
    const val MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER = 12

    val SHOWROOM_ENTRY_POINT_IMAGES = listOf(
        Image(url = "$FASTLY_CDN_BASE_URL/4a4827f7a914d136c9760bd60f740845831cbefec02cb7a9dd8a4c25fd87febf.jpeg"),
        Image(url = "$FASTLY_CDN_BASE_URL/eb182fe962f86cecf7da9313381b12c262cf165d039fef918fad5b3e78f7bc7f.jpeg"),
        Image(url = "$FASTLY_CDN_BASE_URL/20ecc878c046087c8f2ff4c6dbd80ccf300143b47b4a26192fbf0ec164d84bee.jpeg"),
        Image(url = "$FASTLY_CDN_BASE_URL/4942ea08622f7d928b934ae91182fe6b230c172c3e7a3470a3e2565fef8ae10b.jpeg"),
        Image(url = "$FASTLY_CDN_BASE_URL/89b1d3df4b86c7e4911ebfa541ba8b83d493aaac7944b606acd1be48661456dc.png"),
    )
}
