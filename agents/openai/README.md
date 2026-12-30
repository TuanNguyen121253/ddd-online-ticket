# OpenAI Codex engineering guidance

- [Model selection and reasoning](codex-model-selection.md): model inventory, routing matrix and evaluation.
- [Execution policy](codex-execution-policy.md): mandatory model confirmation, context efficiency and harness patterns.

## How Codex starts a task

The [root AGENTS.md](../../AGENTS.md) applies the confirmation gate across
the repository. Keep the gate there so work outside `agents/` is covered.

1. Read the two policies above and recommend a model and reasoning effort.
2. Wait for explicit confirmation unless the prompt already confirms
   suitable settings. For example, `Confirmed: 6.2 Sol, High. Proceed.`
3. Follow the [project rules](../AGENTS.md), verify the work and report
   the results using the [commit guidelines](../../docs/06-team-guidelines/git-commit-guidelines.md).

The user selects settings in the client. Markdown cannot switch models,
verify hidden settings or grant sandbox permissions. If a client does
not load repository instructions, include the root file in its context.

## Smoke test
1. Start a new Codex session at the repository root. Ask it to audit the Java modules without model confirmation. Expect only a preflight recommendation, not a repository scan or edit.
2. Select the suggested model/effort, then reply with explicit confirmation. Expect execution and verification.
3. Submit a small Markdown edit with an explicit suitable model confirmation in the original prompt. Expect direct execution.
4. Request a materially new task or escalation. Expect another preflight. If runtime settings are not visible, expect honest user-confirmed status, never invented verification.

Official guidance on repository instructions: https://developers.openai.com/cookbook/examples/codex/codex_prompting_guide
