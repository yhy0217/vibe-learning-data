# Faire Marketplace Integration Guide

## Overview

The Faire Marketplace API enables brands to list products, manage inventory, and
process wholesale orders programmatically. It uses REST conventions with JSON
payloads and OAuth 2.0 for authentication.

## Authentication

All API requests require a valid Bearer token. Tokens are issued via the
`/auth/token` endpoint and expire after 24 hours. Include the token in the
`Authorization` header of every request.

## Key Endpoints

- `GET /products` — List all products for the authenticated brand.
- `POST /products` — Create a new product listing.
- `PUT /products/{id}` — Update an existing product.
- `DELETE /products/{id}` — Remove a product from the marketplace.
- `GET /orders` — Fetch all incoming wholesale orders.
- `PUT /orders/{id}/accept` — Accept a pending order.
- `PUT /orders/{id}/decline` — Decline a pending order.

## Rate Limits

Requests are limited to 100 per minute per API key. Exceeding the limit returns
a `429 Too Many Requests` response with a `Retry-After` header indicating when
to retry.

## Webhooks

Subscribe to real-time order events via `POST /webhooks`. Supported events:
`order.created`, `order.accepted`, `order.shipped`, `order.cancelled`.
Each webhook delivery includes an HMAC-SHA256 signature for verification.
