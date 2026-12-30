# Repository instructions for ddd-online-ticket

## Codex model selection and execution gate
For every new task, first read `agents/openai/codex-model-selection.md` and `agents/openai/codex-execution-policy.md` unless their current contents are already in context. Follow their mandatory preflight before substantive work. Recommend an available model and reasoning effort, identify whether the active settings are verified or unknown, suggest a concise efficiency improvement where useful, and stop until the user explicitly confirms the selected settings for the task. A valid explicit confirmation in the initial prompt is sufficient when the settings are suitable. Never claim to verify or change runtime settings without evidence. After confirmation, execute within scope and verify results. Reconfirm material model/effort changes or new objectives.

## Project rules

After confirmation, read and follow [agents/AGENTS.md](agents/AGENTS.md)
for project conventions, build commands, documentation impact and commits.
Apply these rules throughout the repository.
