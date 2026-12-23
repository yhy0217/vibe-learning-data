# Subagent Tool Usage Guidance

**Always use the Read tool for file reading.** Do not use Bash commands such as `sed`, `awk`, `cat`, `head`, or `tail` to read file contents — these are classified as potentially destructive and will trigger permission prompts.

- Use the **Read tool** to read any file passed as an input path.
- If a file exceeds the Read tool's default line limit (~2000 lines), use its `offset` and `limit` parameters to read it in chunks.
- Apply this rule to every file read in this task: reference documents, artifact files, and any supplementary paths.
