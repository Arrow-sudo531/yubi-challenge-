# AI Assistance Log

Tools used: Claude Code (desktop app), model Claude Opus 5.5 (`claude-opus-5-5`).

Each entry records a real mistake in AI output: what was wrong, how it was found, and the fix.
Entries are only added when an actual mistake occurs.

| # | Date (IST) | What was wrong | How it was found | Fix |
|---|------------|----------------|------------------|-----|
| 1 | 2026-12-06 | The first Dockerfile ran `mvn dependency:go-offline \|\| true` before `mvn verify`, meant to cache dependencies. It downloaded every plugin's full dependency tree, including ones the build never runs, and `\|\| true` would have hidden a failure. | Timing `docker build --no-cache`: the go-offline step alone took 124–139 s of the 155 s build with images cached, so `make run` was nearly over the 3-minute limit. | Removed go-offline. `mvn verify` now downloads only what it uses (16 parallel downloads), with a BuildKit cache mount for local rebuilds. The Maven step dropped to 47 s on a cold cache. |
