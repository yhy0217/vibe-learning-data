package com.faire.misk.portkey

/**
 * Restricts a web action to Faire users whose requests Portkey forwarded and [PortkeyUserAuthModule] verified.
 *
 * Wiring:
 * - Install `PortkeyUserAuthModule(secretKey)` before `FaireMiskServiceModule`, so its authenticator runs first in
 *   the `MiskCallerAuthenticator` chain.
 * - Give each service its own `SecretConfigKey` for the Portkey secret. Never share one key across services.
 * - Annotate the web action method (for example an MCP `@McpPost` action) with `@PortkeyUserAccess`, plus optional
 *   method-level `@RequiredCapabilities([CapabilityEnum...])` to require specific Okta admin capabilities.
 *
 * Reading the caller: inject `ActionScopedOptional<PortkeyUser>` (or `ActionScoped<Optional<PortkeyUser>>`) to get the
 * verified, lowercased `@faire.com` or `@ext.faire.com` [PortkeyUser.email] and resolved [PortkeyUser.capabilities].
 *
 * Guardrails:
 * - Place `@RequiredCapabilities` on the `@PortkeyUserAccess` function, never on the action class and never empty.
 * - Never combine with `@Unauthenticated` or any other access annotation that admits callers without the
 *   `portkey-user` capability.
 * - Expose only the exact path on webhook ingress (for example `^/mcp$`, never a prefix wildcard). Portkey must be the
 *   only client of that route: it overwrites `X-User-Claims` from the user's Okta OAuth session and injects
 *   `x-portkey-secret`.
 * - SSO users and service-to-service callers never receive the `portkey-user` capability, so they get 401 or 403.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class PortkeyUserAccess
