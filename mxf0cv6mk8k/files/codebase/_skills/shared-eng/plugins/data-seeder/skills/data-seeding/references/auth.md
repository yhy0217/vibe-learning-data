# Data-seeder auth

Read this instead of copying auth rules into other skills. Apply before any `faire`, S3, or
`./run_script` call.

## Cloud / CI

Use this mode when any of these is true: `DATA_SEEDER_AUTH_MODE=cloud`, `CI=true`, or either
`E2E_ADMIN_PASSWORD` / `E2E_ADMIN_USER_TOKEN` is set.

Require **both** `E2E_ADMIN_PASSWORD` and `E2E_ADMIN_USER_TOKEN`. Do not run `faire sso`,
`faire sso --check`, or `faire whoami`. Missing secret → fail fast with the secret names.

```bash
DATA_SEEDER_AUTH_MODE="${DATA_SEEDER_AUTH_MODE:-auto}"
if [ "$DATA_SEEDER_AUTH_MODE" = "auto" ]; then
  if [ "${CI:-}" = "true" ] || [ -n "${E2E_ADMIN_PASSWORD:-}" ] || [ -n "${E2E_ADMIN_USER_TOKEN:-}" ]; then
    DATA_SEEDER_AUTH_MODE="cloud"
  else
    DATA_SEEDER_AUTH_MODE="local"
  fi
fi
export DATA_SEEDER_AUTH_MODE
if [ "$DATA_SEEDER_AUTH_MODE" = "cloud" ]; then
  : "${E2E_ADMIN_PASSWORD:?E2E_ADMIN_PASSWORD is required in cloud mode}"
  : "${E2E_ADMIN_USER_TOKEN:?E2E_ADMIN_USER_TOKEN is required in cloud mode}"
  export IS_E2E_TEST=true
  export IS_DATA_SEEDER=true
fi
```

## Local

Ask **"Did you run `faire sso`?"** before the first execution or S3 attempt, wait for **yes**,
then run CLI/S3. Do not run SSO commands yourself. Do not probe with `faire whoami`.

If a later S3/CLI call fails with `AccessDenied`, `NoCredentialsError`, or
`Unable to locate credentials` and SSO was not confirmed this session, ask the same question,
wait for **yes**, and retry once.

## Generated scripts

Do not add `faire sso`, `faire sso --check`, or `faire whoami` to generated scripts. CI uses
E2E secrets; local callers confirm SSO before running the script.
