package com.faire.misk.authentication

/**
 * Enables access to this endpoint from other Faire environments. Those environments need to know the secret key for
 * this environment and sign the request using [TODO(Sean Benoit): Make a class for easily signing requests].
 * The secret key should be stored in [CoreConfigKey.CROSS_ENV_SIGNATURE_SECRET]
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class CrossEnvAccess
