# Changes in Orbit

Orbit is a modified, non-commercial fork of **MobiInfer-Android** by
IPADS-SAI (original Copyright 2026 Erhu Feng).

This repository contains changes made by sinmyz, including:

- Rebranded the Android app as Orbit and replaced its icon/About screen.
- Added the in-app About screen with upstream attribution.
- Added GitHub Releases API update checking.
- Removed the original crash-report upload endpoint.
- Added the Orbit public-release and build documentation.
- Pinned the upstream inference engine as an `engine` submodule.

The original copyright, `LICENSE`, `THIRD_PARTY_NOTICES.md`, and license texts
are retained. The Android app is under Apache 2.0 plus the additional
commercial-use terms; the inference engine is MIT. Non-commercial use is
permitted; commercial use requires a separate written agreement with the
copyright holder.

Upstream: https://github.com/IPADS-SAI/Mobiinfer-Android

## Optimization scope

Orbit changes are limited to the Android application layer. The project does not
modify, rebuild, or vendor a patched inference engine, and does not change model
weights, quantization, KV-cache precision, context length, or decoding
algorithms. Performance-mode tuning consists only of `runtime.json` overrides
written by the app; native inference remains the pinned upstream engine.

## Orbit v0.0.3

- Fixed double leading `v` in the drawer version label.
- Recategorised the Parameters & Diagnostics page; performance and diagnostics are separate groups.
- Added a settings button to the chat toolbar.
- Added the "Direct Work Assistant" built-in role preset.

## Orbit v0.0.4

- Removed DDTree speculative-tree switch and runtime overrides; legacy DDTree keys are restored/removed.
- Added a default-off experimental 90% memory utilization ceiling (90% of physical RAM) that takes effect on next model load and overrides the static-window experiment.

## Orbit v0.0.5

- Removed the experimental 90% memory utilization switch and its budget override.
- Performance mode no longer forces an 8000 MB memory budget; it keeps elastic resize and applies I/O/prefetch/prefill tuning only.

## Orbit v0.0.6

- Added opt-in AskUser tool (default off) with a foreground question dialog and free-text/choice answers.
- Performance mode now applies prefill-oriented runtime tuning across context lengths (io_threads 24, prefill warm threads 16, warm rows 1024, rank-first 1, prefill prefetch 1).

## Orbit v0.0.7

- AskUser now opens as a bottom sheet with option buttons and an always-available custom answer field.

## Orbit v0.0.9

- AskUser options are selectable and require the Confirm button; custom answer is submitted by Confirm.
- Performance mode prefill experiment: prefill_split=1 and prefill_prefetch=1 (prefill_warm_threads remains 8, io_threads 16, lookahead 4).

## Orbit v0.0.10

- Cancelled the prefill split/prefetch experiment.
- Added opt-in aggregate system tools: calendar_reminder, clipboard_share, app_control, device_control.
- Compacted agent-tool system prompt and AskUser schema to reduce prompt tokens; new tools default off.

## Orbit 0.1.1

- Restored app-level prefill acceleration overrides (io_threads=24, prefill_warm_threads=16, warm rows 1024, rank-first 1, prefetch 1, split 1).
- AskUser bottom sheet with selectable options, custom answer, and Confirm.
- Four opt-in aggregate system tools remain available (default off).
- Agent-tool prompt/schema compaction remains.
- Native engine and prebuilt JNI are unchanged from upstream v0.5.16.1.
