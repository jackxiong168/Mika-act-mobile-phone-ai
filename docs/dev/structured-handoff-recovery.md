# Structured ask_user handoff and invalid-argument recovery

On 2026-12-21 an XHS candidate handoff failed while the OnePlus physical
display was off and no screen-lock credential was configured. Clipboard read
succeeded; the candidate JSON exceeded AskUser's 1000 UTF-16 code-unit limit.
The tool returned recoverable invalid_arguments, but the model had marked its
progress complete. AgentLoop entered finalTurn, where ask_user is unavailable,
and ended with CloseoutNoResult. This was not a clipboard failure.

AskUser now exposes maxLength=1000 in its schema and describes the UTF-16
budget. Its prompt tells the model to summarize context while preserving full
identifiers/links and to correct rejected arguments in the same task. Runtime
validation still rejects oversized input; it never silently truncates JSON.
AgentLoop no longer enters completion closeout after a failed tool result.
Existing failure guards and step limits still apply; failed calls are not
automatically replayed.

Hermes matrix discovery instructions separately budget the entire candidate
JSON at 900 UTF-16 units, body at 400 and context at 100. They require one
accurate candidate, a full real link and a successful ask_user checkpoint,
with one correction for invalid arguments. The PC must not accept a rejected
tool call as a completed handoff or bypass article reservations/review.

Regression: AgentLoopInputTest reproduces premature completion plus a
1001-unit question, then checks that a corrected 1000-unit question actually
waits for input and accepts its answer. A second test checks the model-visible
schema limit. Both failed before the patch; all 89 selected input, progress
and loop tests passed afterward. Hermes's 212 matrix tests also passed.

Build/install on this host follows virtual-display-focus-compat.md. Install
the matching Dev APK only with no active task, preserve app data with install
-r, restart its matching USB helper, and verify the installed base.apk hash
against the new local APK. Source changes alone do not update the phone.
Keep prior failed tasks and evidence. A separately authorized publication
test gets a new fixed request ID, one comment at most and the normal PC
text/image verification, single send and finish flow. Record whether the
physical screen remained off or Mika needed to wake it. Do not treat unit
tests or successful clipboard read as full publication acceptance.

## Installed and live acceptance, 2026-12-21

Dev APK rebuilt successfully and installed with `install -r`; local and installed
base.apk SHA-256 both equal
`e9a02ca8caebd5ef64e3f04d60287454a747c0a7f59787843894b460447532e4`.
The matching helper was relaunched after installation; no active tasks existed
before updating. The nine prompt-surface checks also passed.

Authorized new task `15df2d6c-d001-4ae8-8648-0023da2367f8`, run
`20261221-115505-m79hdl`, completed one XHS text-and-image comment on OnePlus
CPH2399 with no lock credential. PC used DeepSeek Flash in a fresh Hermes
session; phone used qwen3.8-flash. Three candidate handoffs were 451, 563 and
387 UTF-16 units; the first was irrelevant and the second already reserved.
Draft and success handoffs were 499 and 333 units. No invalid_arguments
occurred in this run; recovery after rejected arguments is covered by the
regression test, not claimed as a live-triggered recovery.

PC checked the full live editor text and inspected the original screenshot
(SHA-256 `9f727d2492e3d018e8654e0102deb83b3502bc5253738b2a62b72801c2f95f56`)
showing one attachment and an unsent editor. Step 37 tapped Send once; step 38
reported the app's publication success. Native article ID
`6a044a93000000000803e322` reached published; the original phone task reached
done and local cleanup_done=true. No wake/unlock call was issued. Physical
display samples before, during discovery and after were OFF; global power
wakefulness was Awake during virtual-display work and Asleep at the end.
These samples do not establish continuous physical-display monitoring.

Evidence is retained in Hermes profile data directory
`oneplus-screenoff-handoff-fixed-20261221/` and the original task's
`comment-review/<task-id>/` directory. Old failed tasks remain unchanged,
scheduled comments remain disabled, and the ledger is committed locally as
`c9199048`; remote push remains blocked pending destination authorization.
