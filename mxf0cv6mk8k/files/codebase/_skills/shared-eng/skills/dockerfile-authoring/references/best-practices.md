# Dockerfile Best Practices

> Adapted from [Trail of Bits — Dockerfile best practices](https://github.com/trailofbits/skills/blob/main/plugins/devcontainer-setup/skills/devcontainer-setup/references/dockerfile-best-practices.md).
> Devcontainer-specific content from the upstream reference has been omitted.

**At Faire:** Read `faire-conventions.md` first. Faire rules override this file when they
conflict.

## Quick Reference

| Practice                     | Why                                                                            |
| ---------------------------- | ------------------------------------------------------------------------------ |
| Order by change frequency    | Rarely-changing layers first (base, system packages), frequently-changing last |
| Combine related RUN commands | Reduces layers and ensures cache coherence                                     |
| Clean up in same layer       | Don't leave package manager cache in a layer                                   |
| Use multi-stage builds       | Separate build dependencies from runtime, reduce final image size              |
| Pin versions                 | Supply chain security: use `MAJOR.MINOR.PATCH` tags (e.g. `3.21.3`)            |
| Switch to non-root user last | Do root operations first, then `USER app`                                      |
| Use COPY over ADD            | ADD has extra features you usually don't need                                  |
| Use .dockerignore            | Exclude build-irrelevant files to reduce context size                          |

## Base Image Selection

Choose minimal, trusted base images:

- **Docker Official Images** — curated, documented, regularly updated
- **Alpine Linux** — under 6 MB, tightly controlled
- **Verified Publisher** or **Docker-Sponsored Open Source** images

Pin images to specific versions using **`MAJOR.MINOR.PATCH`** tags when available:

```dockerfile
FROM alpine:3.21.3
```

Prefer full three-part version tags over `MAJOR.MINOR` or floating tags. Avoid `latest` — it
can change unexpectedly and cause breaking builds.

## apt-get Best Practices

Always combine `update` with `install` in the same RUN statement:

```dockerfile
RUN apt-get update && apt-get install -y --no-install-recommends \
    curl \
    git \
    vim \
    && rm -rf /var/lib/apt/lists/*
```

**Why combine?** Keeping them separate causes Docker to cache the `update` layer, potentially installing outdated packages on subsequent builds.

**Best practices:**

- Use `--no-install-recommends` to minimize installed packages
- Sort packages alphabetically within each section for easier maintenance and PR reviews
- Clean up with `rm -rf /var/lib/apt/lists/*` in the same layer

## apk Best Practices

Use `--no-cache` when installing packages so there is no cleanup required

```dockerfile
RUN apk add --no-cache curl git vim
```

**Best practices:**

- Sort packages alphabetically within each section for easier maintenance and PR reviews
- Use `--no-cache` to leave no side-effects

## Pipe Safety

When using pipes, prepend `set -o pipefail &&` to fail if any command fails:

```dockerfile
RUN set -o pipefail && curl -fsSL https://example.com/install.sh | bash
```

Without this, a failed `curl` would be masked by a successful `bash`.

## Build arguments

Use `ARG` for versions whether they are in FROM or within other install steps:

```dockerfile
ARG PYTHON_VERSION=3.13.2
```

```dockerfile
# Good
ARG GH_VERSION=v5.20.0
RUN curl -Lf -o /usr/local/bin/gh-token "https://github.com/Link-/gh-token/releases/download/${GH_VERSION}/linux" \
  && chmod +x /usr/local/bin/gh-token
```

```dockerfile
# Bad
RUN curl -Lf -o /usr/local/bin/gh-token "https://github.com/Link-/gh-token/releases/download/v5.20.0/linux" \
  && chmod +x /usr/local/bin/gh-token
```

Using build arguments make it easy to update versions without making Dockerfile changes, such as testing if the next available version build properly.

## Environment Variables

Use `ENV` for paths, versions, and configuration:

```dockerfile
ENV PATH=/app/.local/bin:$PATH
```

Note: `ENV` instructions add metadata, not filesystem layers like `RUN`. Multiple separate `ENV` lines are fine and often more readable than combining them.

## WORKDIR

Always use absolute paths. Avoid `RUN cd ... && command` patterns:

```dockerfile
# Good
WORKDIR /app
RUN make install

# Bad
RUN cd /app && make install
```

## Architecture Support

For AMD64 and ARM64 (Apple Silicon), use the `TARGETARCH` build arg for architecture-specific downloads:

```dockerfile
# Good
ARG TARGETARCH
RUN curl -fsSL "https://example.com/tool-${TARGETARCH}.tar.gz" | tar xz
```

When a vendor uses different arch names than Docker, map from `TARGETARCH`. Even if the image will only be built for a single platform in the end, handling `TARGETARCH`.

```dockerfile
# Good
ARG TARGETARCH
ARG DATADOG_VERSION=v5.20.0
RUN ARCH=$([ "$TARGETARCH" = amd64 ] && echo x64 || echo arm64) \
  && curl -fsSL -o /usr/local/bin/datadog-ci \
    "https://github.com/DataDog/datadog-ci/releases/${DATADOG_VERSION}/download/datadog-ci_linux-${ARCH}" \
  && chmod +x /usr/local/bin/datadog-ci
```

```dockerfile
# Bad
RUN curl -fsSL -o /usr/local/bin/datadog-ci \
    "https://github.com/DataDog/datadog-ci/releases/latest/download/datadog-ci_linux-amd64" \
  && chmod +x /usr/local/bin/datadog-ci
```

## Sources

- [Trail of Bits — Dockerfile best practices](https://github.com/trailofbits/skills/blob/main/plugins/devcontainer-setup/skills/devcontainer-setup/references/dockerfile-best-practices.md)
- [Docker Build Best Practices](https://docs.docker.com/build/building/best-practices/)
