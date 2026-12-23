# Advanced Fairespace Features

Advanced features can be accessed via the `fairespace-client`.

## Using the fairespace-client

### Direct import inside the `frontend` monorepo

The fairespace client can be used either via the direct import when the project is created in the `frontend` repo:

```ts
import { Fairespace } from "@faire/fairespace-client";
```

### Use outside the monorepo

The client can also be loaded as an esm bundle when working outside the monorepo context.

It can be loaded via a script tag:

```html
<script type="module">
  import { Fairespace } from "/_api/client/v1.js";

  const me = await Fairespace.users.me();
</script>
```

The client code can also be pulled locally via `faire space client pull --out ./vendor`. This will include the `.d.mts` file so that you can see what methods are available in the client.

## Features

For a full list of features and how to use them either:

- Inspect the `fairespace-client` package in `frontend` repo directly
- use the `faire space client pull --out <output_path>` and inspect the client types file (`.d.mts`).

The client includes but is not limited to:

- User info: Current users email, username, groups
- Database access: Firestore like DB. Get, Put, Delete, List
- Fairey AI chat
- Websockets
