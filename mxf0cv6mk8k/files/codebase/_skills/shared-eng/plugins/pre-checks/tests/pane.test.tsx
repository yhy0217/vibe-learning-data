import { expect, mock, test } from "claude-code/testing";

const PANE = {
  plugin: "pre-checks",
  component: "Pane",
  requestId: "pre-checks",
  props: {
    title: "Pre-checks",
    isFocused: false,
    bodyColumns: 60,
    placement: "dock",
    scroll: { offset: 0, bodyRows: 20 },
    view: {},
  },
} as const;

const RULES = JSON.stringify({
  version: 1,
  rules: [
    {
      id: "protos",
      paths: ["**/*.proto"],
      remind: { text: "Generated code." },
    },
  ],
});

test("the pane shows a fired rule and the push gate, on every surface", async ($, on) => {
  mock.store(on);
  on("clock.now", () => ({ value: 0 }));
  on("ui.open", () => ({ value: { isPlaced: true } }));
  on("ui.status", () => ({ value: undefined }));
  on("ui.log", () => ({ value: undefined }));
  on("fs.read", () => ({ value: RULES }));
  on("process.run", () => ({
    value: { exitCode: 0, stdout: "/repo\n", stderr: "" },
  }));
  on("tool.call", (_, e) =>
    e.tool === "Bash"
      ? {
          result: {},
          isError: true,
          text: "Pre-push validation failed. The push was blocked.",
        }
      : { result: {} },
  );

  await $.tool.call({
    tool: "Edit",
    file_path: "/repo/api/a.proto",
    old_string: "a",
    new_string: "b",
  });
  await $.tool.call({ tool: "Bash", command: "git push origin HEAD" });

  for (const surface of ["terminal", "desktop", "vscode", "mobile"] as const) {
    const ui = await $.ui.mount({ ...PANE, surface });
    expect(
      await ui.find({ type: "Text", text: /note protos api\/a.proto/ }),
    ).toBeDefined();
    expect(
      await ui.find({ type: "Text", text: /0 allowed, 1 denied/ }),
    ).toBeDefined();
    await ui.unmount();
  }
});
