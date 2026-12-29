# Codex model selection and reasoning policy

Reviewed: 2026-12-29 | Scope: software engineering repositories, including Java multi-module DDD.

## Purpose
Choose the least expensive available model and reasoning effort that can reliably satisfy the task, including verification and potential rework. Model generation, variant, reasoning effort and execution mode are separate choices. Do not infer price or capability from a variant name alone.

## Model inventory
The following labels were reported by the repository owner in Codex. Recommendations for older models are local heuristics, not measured benchmark rankings or guaranteed product capabilities. Confirm actual availability in the model picker; API capabilities and pricing are not necessarily Codex entitlements.

| Model | Suggested use | Default effort |
|---|---|---|
| 6.3 Astra | Difficult cross-module architecture, concurrency, uncertain root causes, high-risk verification | High |
| 6.2 Astra | Alternative for complex engineering and audit work | High |
| 6.2 Sol | Default for most coding, documentation, tests and bounded agent workflows | Medium |
| 6.1 Sol | Alternative for focused implementation and analysis | Medium |
| 6.1 Terra | Visual/UI investigation; bounded routine tasks if validated | Medium |
| 6 Astra | Alternative for demanding reasoning when newer models unavailable | High |
| 6 Sol | Alternative for general engineering | Medium |
| 5.6 Sol | Focused maintenance and implementation | Medium |
| 5.6 Terra | Low-risk bounded maintenance, subject to evaluation | Low/Medium |
| 5.6 Luna | Small repeatable tasks, subject to evaluation | Low |
| 5.5 (no variant shown) | Legacy fallback for simple tasks with explicit checks | Low/Medium |

OpenAI currently identifies 6.3 Astra as its flagship for complex coding and 6.2 Sol as the usual starting point for Codex. Its model-selection guide highlights 6.1 Terra for visual reasoning. The remaining entries are practical routing suggestions, not official relative rankings. Use only effort settings exposed by the current client.

## Routing by task

| Task | Preferred model | Effort |
|---|---|---|
| Rename headings, fix links, formatting | 5.6 Luna or 6.2 Sol | Low |
| Explain a known Java class or update a bounded document | 6.2 Sol | Low/Medium |
| Implement a normal feature, add tests, produce PlantUML from known flows | 6.2 Sol | Medium |
| Diagnose a bounded bug, review a module, reconcile documentation with source | 6.2 Sol | High |
| First full repository audit with uncertain architecture | 6.3 Astra | High |
| Cross-module transactions, locking, race conditions, cache consistency | 6.3 Astra | High; Extra High if needed |
| Security-sensitive or difficult correctness review | 6.3 Astra | High; escalate if evidence warrants |
| Screenshot or visual UI investigation | 6.1 Terra | Medium |
| Implement an approved documentation audit plan | 6.2 Sol | Medium/High |
| Independent final review of high-risk findings | 6.3 Astra | High |

Low: clear, bounded, reversible work. Medium: normal reasoning and implementation. High: ambiguous behavior, several dependencies, or substantial correctness requirements. Extra High: unresolved difficult reasoning or costly errors; not simply a large file count. Use Max or persistent modes only if actually available and justified by failed lower-effort attempts or exceptional complexity; avoid automatic escalation.

## Decision process
1. Classify scope, ambiguity, risk, required tools, acceptance checks and reuse opportunities from the prompt.
2. Choose a model and effort using the table as a baseline, not a fixed ranking. Prefer the current model if it is already suitable and economical.
3. Suggest a cheaper alternative or split only if it improves expected cost per verified result.
4. Follow the mandatory confirmation gate in [codex-execution-policy.md](codex-execution-policy.md).
5. Escalate only when evidence indicates that the current approach is insufficient. Do not silently switch or restart; preserve the useful evidence and obtain confirmation.

## Java DDD example
For a five-module project (`start`, `controller`, `application`, `domain`, `infrastructure`), first map actual Maven dependencies, entry points, workflows and existing documents. A repository-wide audit may warrant 6.3 Astra High; use 6.2 Sol for bounded document fixes afterward. Verify important claims against source paths, methods, configuration and tests. Separate observed behavior, inferred behavior, textbook DDD and proposed changes. Never describe unimplemented mechanisms as existing features. Use Astra for independent review of transaction boundaries, Redis consistency and dependency cycles if needed.

## Measuring effectiveness
Compare representative tasks with the same repository revision and acceptance criteria. Record model, effort, outcome, elapsed time, available usage metrics, rework and failed checks. Compare total cost per accepted result, not just the initial response length. Do not invent token counts when the client does not expose them. Revisit this guide when available models change; do not require a network lookup on every prompt.

## Official references
- https://developers.openai.com/api/docs/guides/model-selection
- https://developers.openai.com/api/docs/models
- https://developers.openai.com/api/docs/guides/reasoning
- https://developers.openai.com/api/docs/guides/latest-model
