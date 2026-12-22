package com.faire.vendor.sapient.modules

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.core.wire.UnfilteredWireMessageTypeAdapterFactory
import com.faire.proto.sapient.SapientWebhookEvent.Event
import com.faire.proto.sapient.SapientWebhookEvent.Milestone
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.vendor.sapient.api.SapientServiceApi
import com.faire.vendor.sapient.auth.SapientAuthenticator
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.inject.Provides
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create
import java.lang.reflect.Type

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ForSapient

@TagProductArea(ProductArea.SAPIENT)
object SapientModule : KAbstractModule() {

    @Singleton
    @Provides
    @ForSapient
    internal fun providesGsonForSapient(wireTypeAdapterFactory: UnfilteredWireMessageTypeAdapterFactory): Gson {
        return GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.UPPER_CAMEL_CASE)
            .registerTypeAdapterFactory(wireTypeAdapterFactory)
            .registerTypeAdapter(
                Milestone::class.java,
                object : JsonDeserializer<Milestone> {
                    override fun deserialize(
                        json: JsonElement,
                        typeOfT: Type,
                        context: JsonDeserializationContext,
                    ): Milestone {
                        val milestoneName = json.asString

                        return if (milestoneName.isEmpty()) {
                            Milestone.MILESTONE_UNKNOWN
                        } else {
                            // To upper-snake-case
                            val formattedMilestoneName = milestoneName.trim().uppercase()
                                .replace("\\s".toRegex(), "_")
                                .replace("[^A-Z_]".toRegex(), "")
                            Milestone.valueOf(formattedMilestoneName)
                        }
                    }
                },
            )
            .registerTypeAdapter(
                Event.Type::class.java,
                object : JsonDeserializer<Event.Type> {
                    override fun deserialize(
                        json: JsonElement,
                        typeOfT: Type,
                        context: JsonDeserializationContext,
                    ): Event.Type {
                        val eventType = json.asString

                        return if (eventType.isEmpty()) {
                            Event.Type.TYPE_UNKNOWN
                        } else {
                            // To uppercase
                            val formattedEventType = eventType.trim().uppercase()
                            Event.Type.valueOf(formattedEventType)
                        }
                    }
                },
            )
            .create()
    }

    @Provides
    @Singleton
    internal fun providesSapientServiceApi(
        configVars: ConfigVars,
        secretConfigVars: SecretConfigVars,
        @ForSapient gson: Gson,
        okHttpClient: OkHttpClient,
        clock: Clock,
    ): SapientServiceApi {
        val apiUrl = configVars.getString(BackendConfigKey.SAPIENT_API_URL)
        val authApiUrl = configVars.getString(BackendConfigKey.SAPIENT_AUTH_API_URL)
        val clientId = secretConfigVars.getSecretWithFallback(
            BackendSecretConfigKey.SAPIENT_CLIENT_ID,
            BackendConfigKey.SAPIENT_CLIENT_ID,
        ).unsafelyDecode()
        val clientSecret = secretConfigVars.getSecretWithFallback(
            BackendSecretConfigKey.SAPIENT_CLIENT_SECRET,
            BackendConfigKey.SAPIENT_CLIENT_SECRET,
        ).unsafelyDecode()

        val authenticator = SapientAuthenticator(
            clock = clock,
            apiAuthUrl = authApiUrl,
            clientId = clientId,
            clientSecret = clientSecret,
            okHttpClient = okHttpClient,
        )

        val sapientOkHttpClient = okHttpClient
            .newBuilder()
            .authenticator(authenticator)
            .build()

        val retrofit = Retrofit.Builder()
            .client(sapientOkHttpClient)
            .baseUrl(apiUrl)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()

        return retrofit.create<SapientServiceApi>()
    }
}
