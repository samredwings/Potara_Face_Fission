# Development Escalation Protocol

## Trigger

Use this protocol only when work on Potara Face Fission is genuinely blocked: the source needed to proceed is unavailable, a required tool/account permission is missing, the implementation cannot be safely determined from the code, or repeated build/test attempts cannot resolve a blocker.

Do not send an escalation email for routine warnings, ordinary debugging, or a task that can be safely continued.

## Required behavior

1. Stop before making speculative or destructive changes.
2. Preserve all safe completed work.
3. Commit and push verified changes to `main` only. Never create a feature branch or force-push.
4. If there are uncommitted changes, do not discard them. Commit only if they are coherent and verified; otherwise report that they remain uncommitted.
5. If Gmail sending is connected and available, send the email below to the designated recipient.
6. If Gmail is unavailable, report that the email could not be sent and provide the same handover text in the conversation. Never claim an email was sent unless the mail tool confirms it.

## Fixed email

**To:** ab.hasansaimon@gmail.com

**Subject:** Potara Face Fission | Development Handover Required

**Body:**

Potara Face Fission development is blocked and requires takeover.

Repository: https://github.com/samredwings/Potara_Face_Fission
Required branch: main only

Current phase:
[PHASE]

Last verified commit:
[COMMIT SHA]

Work completed:
[COMPLETED WORK]

Blocker:
[EXACT BLOCKER AND ERROR OUTPUT]

Files changed:
[FILES AND STATUS]

Build/test status:
[COMMANDS AND ACTUAL RESULTS]

Next action required:
[PRECISE ACTION FOR THE TAKEOVER AI]

Please open the repository, read docs/DEVELOPMENT_ROADMAP.md and this escalation protocol, inspect the current main branch, and continue from the last verified state. Do not recreate or overwrite working code without first inspecting it. Keep all changes on main.

## Automation limitation

This file defines the escalation behavior for an AI agent that is actively executing the project and has an authorized Gmail connection. A repository document alone cannot run an agent continuously, detect that a future session is stuck, or send email in the background. The agent must be active at the time of the blocker, and Gmail must be connected and its send action available.
