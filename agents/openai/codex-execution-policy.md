# Codex execution policy: model confirmation and efficient agent work

## Mandatory preflight — every new task
Before substantive analysis, repository scanning, edits, tests, external lookups or delegation, evaluate the prompt using [codex-model-selection.md](codex-model-selection.md). Reading applicable instructions and the routing guide is permitted during preflight. Keep preflight short. Do not perform the requested work before confirmation.

Return this compact format:

```text
Recommended: <generation + variant> | <reasoning effort>
Current: <verified runtime model/effort, or unknown>
Reason: <one sentence about scope, risk and cost>
Workflow: <direct / phased / delegated, with one useful optimization>
Confirm: <specific action required>
```

- If the current model is different, ask the user to select the recommended model and effort (or explicitly approve a suitable alternative). Stop the turn.
- If the current model already matches, ask the user to confirm it before proceeding. Stop the turn.
- If runtime identity is unavailable, state `unknown`; ask the user to verify the picker and confirm the exact model and effort. Do not infer runtime identity from a configuration file, prior response, or your own name. Configuration can describe defaults rather than the active session.
- A valid confirmation names the model and effort, e.g. `Confirmed: 6.2 Sol, Medium. Proceed.` If the user explicitly chooses a different configuration, acknowledge that choice and proceed only if capable; explain material limitations first.
- If trustworthy runtime metadata contradicts the confirmation, stop and request correction. If metadata is unavailable, label the selection user-confirmed, not independently verified. Never claim to have switched the model unless a supported control actually did so.
- A prompt that already explicitly confirms a suitable model and effort for that task satisfies the confirmation gate; no redundant turn is required. If the selected settings are unsuitable, recommend a change and stop.
- After confirmation, execute the approved task without repeatedly requesting confirmation for ordinary subtasks. A new objective or necessary material escalation requires a new preflight. Do not silently change model, effort or scope.
- This is a conversational policy, not a hard runtime enforcement mechanism. A custom harness can enforce it by validating selected model/effort and approval state before dispatching task tools. For unattended jobs, use an explicitly preapproved model/effort and bounded scope supplied by the caller; otherwise stop.

## Token-efficient execution
Use the simplest harness that achieves a verified result. Offer at most one or two actionable optimizations during preflight; omit generic advice when none is useful.

1. Start with targeted discovery: relevant instructions, `git status --short`, tracked file paths (`git ls-files`), module POMs and relevant symbols (`rg`). Read bounded excerpts before whole files; expand when necessary for correctness. For a full audit, track coverage and exclusions rather than claiming exhaustive review from samples.
2. Exclude build outputs, `.git` internals, dependency caches, binaries, database volumes and irrelevant logs. Never read or echo secrets unnecessarily. Do not blanket-exclude source, tests or configuration needed for correctness.
3. Reuse verified findings, architecture maps and existing documentation. Check the revision and changed files before relying on prior artifacts. Avoid repeated full scans and duplicating explanations across documents.
4. Prefer deterministic tools for file inventory, dependency checks, search, compilation, linting, test execution and diff validation. Ask the model to interpret results, not simulate checks. Limit output to meaningful diagnostics and retrieve more only when required.
5. Use one agent for short or tightly coupled tasks. Use bounded parallel read-only subagents only for genuinely independent investigations with sufficient benefit to offset duplicated context and coordination. If supported and approved, route routine subtasks to cheaper models; never silently override the confirmed primary model or spend authorization. Define file ownership and prevent concurrent edits to shared files. The primary agent integrates and verifies findings.
6. For long tasks, maintain a compact checkpoint with task ID, revision, scope, decisions, evidence paths, completed checks, unresolved risks and next actions. Reuse supported session continuation/compaction rather than pasting full transcripts. Store checkpoints only when useful and permitted; do not create project clutter for tiny tasks.
7. Keep durable instructions short in root `AGENTS.md`; keep detailed references on demand. Consider a reusable skill for repeated workflows with a stable trigger, inputs, scripts and verification steps. Use MCP/connectors only when they provide necessary authoritative context; avoid loading unrelated tools or resources.
8. Run the smallest meaningful validation set, then expand for cross-module or high-risk changes. Inspect the final diff, including unrelated changes that must be preserved. Never claim checks passed unless executed successfully.
9. Final response: changes, evidence, checks/results, limitations and next action if needed. Do not paste entire files that were already written unless asked. Stop when acceptance criteria are met; do not create extra documents or perform speculative refactoring.

## Harness engineering patterns
- Direct: one prompt, relevant context, small patch and verification. Default for bounded tasks.
- Phased: discovery → evidence-backed audit/plan → scoped implementation → verification. Use for repository-wide or risky work; checkpoints enable cheaper execution models after difficult analysis.
- Delegated: independent read-only investigations → structured findings → one integrator. Use only when parallelism or specialization has measurable value.
- Deterministic harness: scripts/CI validate repeatable invariants; agents handle ambiguous analysis. If building a custom orchestrator, enforce model selection, tool permissions, budgets, timeouts, retry limits and approval gates outside prompts. Do not assume every Codex client exposes these controls.

For the Java DDD repository, a phased architecture/documentation audit may use Astra for discovery and judgment, Sol for scoped Markdown changes, and targeted tests or source checks for verification. Do not automatically launch five agents just because there are five modules.

## Example preflight

```text
Recommended: 6.3 Astra | High
Current: unknown
Reason: A cross-module audit must reconcile Maven dependencies, business flows and existing documentation.
Workflow: Phased; capture an evidence map once, then use Sol for bounded documentation edits after a separate confirmation.
Confirm: Select 6.3 Astra / High and reply "Confirmed: 6.3 Astra, High. Proceed."
```

## References
- https://developers.openai.com/cookbook/examples/codex/codex_prompting_guide
- https://developers.openai.com/cookbook/examples/codex/iterating-development-workflows-with-codex
- https://developers.openai.com/blog/rethinking-skills-and-prompts-for-gpt-6-astra
- https://developers.openai.com/blog/codex-as-a-platform
- https://developers.openai.com/blog/run-long-horizon-tasks-with-codex
- https://developers.openai.com/api/docs/guides/responses-multi-agent
