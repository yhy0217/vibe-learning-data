package com.faire.test.shop_integration

import com.faire.core.http.FaireApiConfig
import misk.client.HttpClientsConfig
import misk.config.Config
import misk.web.WebConfig

internal data class BrandsShopifyTestConfig(
    val web: WebConfig,
    val faire_api: FaireApiConfig,
    val http_clients: HttpClientsConfig,
) : Config
