export type PreCheckStatus = "reminded" | "running" | "passed" | "failed";

export type PreCheckRow = {
  /** `<rule id>|<repo-relative path>`: one row per rule per file. */
  key: string;
  ruleId: string;
  path: string;
  status: PreCheckStatus;
  /** Wall time of the background check, when it has run. */
  ms?: number;
  /** Last lines of a failed check's output. */
  tail?: string;
};

export type PreCheckGate = {
  allowed: number;
  denied: number;
  /** Why the last push was denied, from `faire agent pre-push-validation`. */
  lastDenied?: string;
};

declare module "claude-code" {
  interface PluginState {
    "pre-checks": {
      rows: Shaped<PreCheckRow[]>;
      gate: Shaped<PreCheckGate>;
    };
  }
}
