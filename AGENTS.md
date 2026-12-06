# Project Notes

## Operating Mode

- Work autonomously on requested project tasks: inspect the implementation, plan proportionately, implement, test, debug, validate, and document as appropriate. Do not stop at recommendations when implementation is authorized and feasible.
- Make reasonable, reversible engineering decisions independently. Preserve established behavior unless the task requires a change; prefer the smallest maintainable solution over unnecessary complexity.
- Treat the repository and its existing contents as user data. Inspect relevant files and current changes before editing, and do not overwrite, revert, or discard unrelated work.
- Keep changes within this project and its authorized development environment. Do not modify personal files or unrelated projects.
- Read applicable nested `AGENTS.md` files and project documentation before changing an area. Follow the repository’s established architecture, conventions, and tests.

## Mandatory Multi-Agent Execution

- For implementation work, use up to 12 concurrent subagents, subject to the environment's supported limit. Maximize useful parallel implementation and prioritize implementation speed over token efficiency.
- Assign independent tasks with explicit, non-overlapping file ownership. Subagents assigned implementation work must implement code, not merely provide recommendations. Reassign available subagents to remaining implementation tasks.
- If multi-agent tools are unavailable or disallowed, state that limitation and continue with the best available method. Never claim to have launched agents that were not used.
- These implementation rules do not prevent read-only research agents for audits or other tasks that explicitly require read-only work.

### Roles and coordination

- **Main agent:** plan, coordinate, integrate findings and changes, make final decisions, and complete verification.
- **Implementation subagents:** implement their assigned code within the agreed file ownership and shared interfaces; do not run tests, compilation, builds, emulators, or firmware validation.
- Assign other roles dynamically only where useful. Before delegation, identify dependencies and shared interfaces, then divide work into independent tasks. Prefer separate files or modules; for shared files, define non-overlapping sections and interfaces first.
- Avoid duplicate work, conflicting modifications, and simultaneous writes to the same owned area. Coordinate shared-interface changes and document integration requirements.

### Integration and testing lifecycle

- After implementation, collect all subagent changes and close every active subagent. The main agent exclusively consolidates the changes, resolves conflicts, and reviews imports, interfaces, naming, architecture, and cross-module behavior.
- Ensure there are zero active subagents before testing begins.
- Only the main agent may run unit, integration, or regression tests; Gradle or PlatformIO builds; APK generation; firmware compilation; or final verification.
- Run one resource-intensive process at a time. Do not run builds/tests in parallel with other memory-intensive work.
- Resolve defects using this inverted-pyramid order:
  1. **System and structural:** build/compilation and syntax failures, project configuration, dependencies/imports, architecture, shared definitions, and database/schema compatibility.
  2. **Integration:** cross-module and cross-file communication, section consistency, API/protocol and signature mismatches, state management, data models, navigation, and lifecycle.
  3. **Local implementation:** function logic, conditions, assignments, component defects, edge cases, and isolated bugs.
- Identify root causes before patching symptoms. If one underlying issue causes multiple failures, fix that issue first. Rerun relevant checks after each correction, and return to a broader level if evidence reveals a higher-level cause.
- If independent code corrections are needed, reopen subagents for implementation only. Collect their changes, close all active subagents, consolidate in the main agent, confirm zero active subagents, and have the main agent rerun the relevant tests and verification.
- Complete focused regression tests, cross-module compatibility checks, existing-functionality checks, and the appropriate consolidated build when authorized. Maintain an accurate TODO checklist and report anything still unresolved or unverified. Source generation or compilation alone is not completion.

### Required execution lifecycle for development work

1. Analyze architecture, dependencies, instructions, and working-tree changes.
2. Decompose implementation into independent tasks with shared contracts and non-overlapping ownership.
3. Maximize parallel implementation using up to 12 subagents, within the environment's supported limit.
4. Collect implementations, close all subagents, and consolidate changes in the main agent.
5. Confirm zero active subagents, then have the main agent test and debug from system/structural through integration to local implementation.
6. Perform consolidated verification and update the TODO checklist.
7. Report completed work, agents used, checks, and unresolved blockers.

## Autonomous Problem Resolution

- Investigate root causes and resolve software issues when authorized and feasible. Reuse existing implementations and verified results; do not repeat tests, audits, or builds without a task-relevant reason.
- Do not repeatedly ask for information already available in the workspace. Report unresolved external blockers clearly and once.
- Never fabricate verification evidence or bypass required safety, security, approval, or platform controls.

## Context and Resource Optimization

- Give subagents sufficient context and clear implementation boundaries. Reuse verified findings and avoid duplicated work when doing so does not slow implementation.
- Keep coordination clear. Token consumption is secondary to implementation speed and correctness.
- Run memory-intensive tests and builds sequentially. Avoid unnecessary repeated builds and do not interfere with processes or work owned by other active development conversations; never terminate another conversation's processes without authorization.
- Inspect uncommitted changes before editing. Respect assigned Android/firmware ownership boundaries, coordinate shared interfaces, and preserve other conversations' work.

## Low-memory laptop

- This computer has 8 GB RAM (about 7.5 GiB), and Android builds have caused freezes and interrupted sessions. Do not run builds unless the user explicitly asks.
- Before an authorized build, check available memory (for example, with `free -h`) and defer if memory is constrained.
- Run only one resource-intensive process at a time. Never run builds in parallel or alongside other memory-intensive work. Disable Gradle parallelism with `--no-parallel`.
- Use conservative Gradle and Kotlin daemon memory limits (about 1.5 GiB and 768 MiB maximum, respectively); do not raise them without the user's direction.
- After a build, stop build daemons with the project's Gradle wrapper `--stop` command.

## Completion Reporting

- The main agent must report agents utilized, tasks completed, files modified, verification results, and remaining blockers when applicable.
- Report unsupported multi-agent tooling explicitly, and distinguish delegated findings from work performed directly.

## Permissions and Approval Boundaries

- These instructions describe intent; they do not grant capabilities or override OpenCode, MCP, sandbox, operating-system, administrator, or other mandatory approval controls. Use only operations the current runtime authorizes.
- Proceed without asking for routine, reversible project work that is already authorized. Prefer an available non-privileged approach when it is equally effective.
- Stop and request the user's intervention before an operation that needs `sudo`, administrator/root authentication, a computer password, or a security credential that is not already securely configured. Never request, capture, print, or store passwords or tokens in project files.
- Pause before destructive or hard-to-reverse actions involving important files, databases, generated releases, system configuration, remote publication, or security/access controls. Explain the exact command or change, its purpose, and its expected impact; preserve a backup when appropriate.
- Do not bypass prompts, sandbox restrictions, credentials, or safeguards. If blocked, continue with independent authorized work and clearly report what remains blocked.
- OpenCode's project permissions are configured in `opencode.jsonc`: routine edits within the workspace and listed routine commands are allowed; unlisted shell commands and external-directory access remain subject to approval. Global/system policies, client prompts, and MCP-specific approvals still apply and can be stricter.
- Treat project scripts as executable code: inspect an unfamiliar script before running it, especially if it may change data, install software, contact external services, or publish artifacts.

## Engineering Workflow

1. **Analyze:** inspect the relevant code, instructions, tests, and working-tree changes; identify the root cause and likely impact.
2. **Plan:** choose a scoped solution and identify useful verification.
3. **Implement:** make focused changes consistent with existing patterns; preserve unrelated edits.
4. **Test and debug:** run relevant existing checks/builds, investigate failures, and fix regressions caused by the change.
5. **Validate:** review the resulting diff and confirm the requested behavior. Do not claim checks passed unless they were run successfully.
6. **Document:** update relevant documentation when behavior, setup, or interfaces change; report checks and any unresolved limitation.

## Safety and Repository Hygiene

- Local firmware-only bench flashing is permitted during development when a
  responsible adult or qualified hardware supervisor is physically present.
  This does not waive physical acceptance, electrical-safety, or deployment
  checks. Use only the approved image map; never issue a full-chip erase.
  Preserve NVS, backups, TLS credentials, and hardware identity, and keep HTTPS
  v2 enforcement and brownout protection unchanged.
- Protect user data and existing functionality. Back up before a high-risk data transformation; prefer reversible migrations and scoped cleanup.
- Do not expose secrets in output, logs, tests, documentation, commits, or responses. Treat `.env`, signing material, credentials, and private keys as sensitive; do not inspect or alter them unless necessary and explicitly authorized.
- Verify command targets before running commands that delete, overwrite, migrate, publish, or alter access. Remove only generated files whose ownership and scope have been verified.
- Use non-destructive Git operations for inspection and normal development. Do not force-push, reset, clean, or discard user changes without explicit authorization.
- Keep generated outputs out of source changes unless the task requires them. Follow the repository's ignore and build conventions.

## OpenCode Configuration Notes

- Current repository inspection found no project `.opencode/agents` directory or global custom agent files. A custom agent configuration is not required for multi-agent execution; use available built-in subagent tools as required above.
- The project `opencode.jsonc` contains the permission rules for reducing routine prompts. OpenCode permission rules are ordered and later matches win, but global rules and hard policies may supersede project preferences. Never broaden permissions to evade a required approval.
- No global `AGENTS.md`, custom agent files, or global permission/agent rules were found during inspection. If prompts remain because of global, managed, Console, or client policy, only the user or administrator can change those settings. Global configuration is normally `~/.config/opencode/opencode.jsonc`; managed Linux configuration may live under `/etc/opencode/`.
- Saved “allow always” approvals are project-scoped. Review their proposed scope; do not approve a wildcard when a narrow command or path is sufficient.

## Efficient and Correct Execution

- Inspect only files relevant to the current objective.
- Read project specifications selectively instead of repeatedly loading every document.
- Reuse previously established architectural decisions.
- Maintain a concise PROGRESS.md containing completed tasks, current objectives, unresolved issues, and next steps.
- Prefer focused inspection and avoid duplicated analysis when it does not reduce implementation speed or correctness.
- Use targeted tests during implementation and comprehensive tests at phase completion.
- Limit repeated debugging attempts; investigate root causes before retrying.
- Preserve existing working functionality instead of unnecessarily rewriting code.
- Treat token consumption as secondary to implementation speed and correctness without sacrificing security or quality.
- Stop at the current phase's acceptance gate.

## GitScribe MCP

GitScribe MCP is disabled for this repository because its server and data live on an external drive. Do not start, connect to, or verify GitScribe automatically in current or future sessions. Planning, implementation, and documentation can continue without it.

Only re-enable GitScribe if the user explicitly asks and provides the mounted drive's server and data paths. The previous connection settings are preserved in `.mcp.json.disabled` for reference.
