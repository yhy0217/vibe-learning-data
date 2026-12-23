import { execFileSync } from "node:child_process";
import { mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { TODAY_MODELS } from "../src/models.ts";
import type { PickedSkill } from "../src/skill-picking.ts";
import { type ReviewerLaunch, launchSkillPicker } from "./launch.ts";

const WORKFLOWS_DIR = new URL("../../", import.meta.url).pathname;
const RENDER = new URL("../scripts/render_prompt.py", import.meta.url).pathname;
export const HAIKU_MODEL = TODAY_MODELS.pick;

export type Renderer = (
  part: ["--operation", string] | ["--system-prompt"],
  vars: Record<string, unknown>,
) => string;

export function renderWithPython(workDir: string): Renderer {
  return (part, vars) => {
    mkdirSync(workDir, { recursive: true });
    const varsPath = join(workDir, "render-vars.json");
    writeFileSync(varsPath, JSON.stringify(vars));
    return execFileSync(
      "uv",
      [
        "run",
        "--frozen",
        "--project",
        WORKFLOWS_DIR,
        "python",
        RENDER,
        ...part,
        "--vars",
        varsPath,
      ],
      { encoding: "utf8" },
    );
  };
}

export type HaikuPickerInput = {
  launch: Omit<
    ReviewerLaunch,
    "model" | "prompt" | "systemPrompt" | "lens" | "selectionPath"
  >;
  templateVars: Record<string, unknown>;
  selectionPath: string;
  render: Renderer;
  model?: string;
};

export async function pickSkillsWithHaiku(
  input: HaikuPickerInput,
): Promise<PickedSkill[]> {
  const run = await launchSkillPicker({
    ...input.launch,
    model: input.model ?? HAIKU_MODEL,
    lens: { skill_id: "skill_picker", triggered_by: [] },
    systemPrompt: input.render(["--system-prompt"], input.templateVars),
    prompt: input.render(
      ["--operation", "select_context_skills"],
      input.templateVars,
    ),
    selectionPath: input.selectionPath,
  });
  return run.selection.skills as PickedSkill[];
}
