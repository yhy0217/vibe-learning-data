# Service configuration

Each enabled service has one file in [services/](services/), named `<service>.yaml`. The run reads every
file with `enabled: true` (or only the one named in the `service` input). The file holds only what cannot
be derived; everything else is looked up at run time (see "Derived at run time").

| Field                                 | Meaning                                                                                                                                                                                                          |
| ------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `service`                             | Short name used in fingerprints and labels: the service's root directory name                                                                                                                                    |
| `datadog_services`                    | Every Datadog `service` tag the service emits, usually `<service>-web` and `<service>-worker`                                                                                                                    |
| `terraform_project`                   | The service's project in platform-configs, `infra/terraform/<pillar>/<service>`                                                                                                                                  |
| `default_owner`                       | Linear team key of the team that owns the service (from its main `ProductArea`, see [ownership.md](ownership.md))                                                                                                |
| `linear_project`                      | The service's Linear health project, which holds every ticket the check files. Create one per service named `<Service> service health`, lead team = `default_owner`, no lead, no target date, status In Progress |
| `datastores`                          | One entry per datastore the service owns (types below)                                                                                                                                                           |
| `checks.max_new_tickets_per_category` | Cap on new tickets per check category per run (default 10)                                                                                                                                                       |
| `checks.max_new_tickets_per_team`     | Cap on new tickets per owning team per run, across categories (default 5; raise once teams keep up)                                                                                                              |
| `checks.disabled`                     | Optional: check IDs to skip, each with the reason in a YAML comment                                                                                                                                              |

## Derived at run time

| Value                                               | How to get it                                                                                                                                                                                                      |
| --------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `{services}`, `{web_services}`, `{worker_services}` | `datadog_services`; names ending in `-web` serve requests, names ending in `-worker` run jobs and consumers                                                                                                        |
| `{metric_scope}`                                    | `env:production,service:<service>-*` when every Datadog service shares the prefix; otherwise `env:production AND service IN (<names>)`                                                                             |
| `{log_scope}`                                       | `env:production service:(<name> OR <name>)`                                                                                                                                                                        |
| `{code}`                                            | The service's directory (`<service>/` and its submodules) plus modules named after it in the monolith and core (`backend/backend-<service>`, `core/core-<service>`). Grep the whole repo when a class is not there |
| Migrations                                          | `<service>/src/main/resources/db/migration/`                                                                                                                                                                       |
| Existing monitors                                   | The `datadog_*monitor*` resources and monitor modules in `terraform_project`                                                                                                                                       |
| `{db_apm_service}`                                  | The `service` of `trace.postgresql.query.hits{env:production} by {service,base_service}` whose `base_service` is one of `{services}` (usually `<service>.cockroachdb`)                                             |
| DynamoDB tables                                     | Every `aws_dynamodb_table` `name` in `terraform_project`, with the environment set to `production`                                                                                                                 |
| Redis replication groups                            | The `faire_redis_cluster` modules in `terraform_project`                                                                                                                                                           |

Never guess a value you can look up; if a lookup returns nothing, report it under "Not covered" in the run report.

## Datastore types

Run the checks that match each entry's `type`. Only datastores the service **owns** are in scope; one the
service only reads belongs to its owner's health check.

| `type`          | Fields                                     | Checks | Status                                                                               |
| --------------- | ------------------------------------------ | ------ | ------------------------------------------------------------------------------------ |
| `cockroachdb`   | `cluster` (CockroachDB Cloud cluster name) | B      | Implemented                                                                          |
| `dynamodb`      | none                                       | D      | Implemented                                                                          |
| `redis`         | none                                       | H      | Partial: CPU, memory, and network are already monitored; key and command checks only |
| `wire_cache`    | none                                       | A4     | Implemented                                                                          |
| `elasticsearch` | `deployment` (Elastic Cloud deployment)    | I      | Not implemented: report "not covered"                                                |
| `scylladb`      | `cluster`                                  | J      | Not implemented: report "not covered"                                                |
| `kafka`, `sqs`  | none                                       | none   | Out of scope: consumer delay and DLQs are monitored by default                       |
| `mysql`         | none                                       | none   | Out of scope: services are moving off MySQL                                          |
