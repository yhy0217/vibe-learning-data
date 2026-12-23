interface Args {
  readonly string: (name: string) => string | undefined;
}

/** Supports `--name value` and `--name=value`. */
export const parseArgs = (argv: readonly string[]): Args => {
  const values = new Map<string, string>();

  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i] ?? "";
    if (!token.startsWith("--")) {
      continue;
    }
    const body = token.slice(2);
    const equals = body.indexOf("=");
    if (equals > 0) {
      values.set(body.slice(0, equals), body.slice(equals + 1));
      continue;
    }
    const next = argv[i + 1];
    if (next !== undefined && !next.startsWith("--")) {
      values.set(body, next);
      i += 1;
    }
  }

  return { string: (name) => values.get(name) };
};
