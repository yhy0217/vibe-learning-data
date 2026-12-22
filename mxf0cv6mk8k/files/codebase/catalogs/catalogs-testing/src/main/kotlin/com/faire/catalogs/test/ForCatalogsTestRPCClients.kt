package com.faire.catalogs.test

import jakarta.inject.Qualifier
import okhttp3.OkHttpClient

/**
 * Used to annotate instances of [OkHttpClient.Builder].
 */
@Qualifier
annotation class ForCatalogsTestRPCClients
