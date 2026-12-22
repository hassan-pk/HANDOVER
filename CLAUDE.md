# Working in this repository

## Parallel agents

- When given a task, split it into independent parts and give them to subagents that run in parallel.
- Run the subagents on the same model as the main session (Opus 5.6 when this rule was written). Do not
  pick a smaller model for them.
- The main session stays free for the user: it answers messages, watches the agents, guides them, and
  combines and checks their work.
