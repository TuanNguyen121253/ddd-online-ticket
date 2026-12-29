# OpenAI Codex engineering guidance

- [Model selection and reasoning](codex-model-selection.md): model inventory, routing matrix and evaluation.
- [Execution policy](codex-execution-policy.md): mandatory model confirmation, context efficiency and harness patterns.

## Activation
These documents are reference files, not automatically loaded global instructions. Merge the following block into the repository-root `AGENTS.md` (create it if absent); preserve existing rules. Do not place the only copy of this instruction in a nested `agents/openai/AGENTS.md`, which would not cover the entire repository.

```markdown
## Codex model selection and execution gate
For every new task, first read `agents/openai/codex-model-selection.md` and `agents/openai/codex-execution-policy.md` unless their current contents are already in context. Follow their mandatory preflight before substantive work. Recommend an available model and reasoning effort, identify whether the active settings are verified or unknown, suggest a concise efficiency improvement where useful, and stop until the user explicitly confirms the selected settings for the task. A valid explicit confirmation in the initial prompt is sufficient when the settings are suitable. Never claim to verify or change runtime settings without evidence. After confirmation, execute within scope and verify results. Reconfirm material model/effort changes or new objectives.
```

For instructions across multiple repositories, install an equivalent concise rule in the Codex global instructions location supported by your client, ensuring referenced guides are accessible. Repository-specific instructions belong in the project root. Codex command-execution rules and sandbox approvals are separate from these behavioral instructions; this Markdown does not enforce model switching at runtime.

## Smoke test
1. Start a new Codex session at the repository root. Ask it to audit the Java modules without model confirmation. Expect only a preflight recommendation, not a repository scan or edit.
2. Select the suggested model/effort, then reply with explicit confirmation. Expect execution and verification.
3. Submit a small Markdown edit with an explicit suitable model confirmation in the original prompt. Expect direct execution.
4. Request a materially new task or escalation. Expect another preflight. If runtime settings are not visible, expect honest user-confirmed status, never invented verification.

Official guidance on repository instructions: https://developers.openai.com/cookbook/examples/codex/codex_prompting_guide
