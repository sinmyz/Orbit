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

## Orbit 0.1.2

- Fixed calendar event creation using 1970 dates; timestamps now accept epoch milliseconds/seconds and ISO strings.
- Added a DSH-style context ring + plus button for file/image actions and context/cache statistics.
- Split the drawer into Models and Settings pages; the top-right button opens Models; About is at the bottom.
- Added license detail dialogs in About.
- Added a launch animation.
- Added a tool-call quota switch (relaxed limits when off) and auto-allow for read-only system queries.
- Restyled tool activity cards.

## Orbit 0.2.1

- Settings page tabs now: Graphics, Performance, Phone control, Diagnostics, About; model tabs are hidden in Settings.
- Language, About, and Check updates moved into Settings.
- Input plus button now opens a bottom sheet with square buttons.
- Splash tagline: 本地运行·离线推理。
- Send button uses an upward arrow; messages entered during generation are queued for the next step.
- Conversation drawer adds content search.

## Orbit 0.2.2

- Fixed Graphics settings visibility when a language model is selected.
- Reworked the input plus sheet with inline context/speed/cache stats and icon-only file/image controls at the bottom.
- Replaced drawer search with a dedicated search sheet to avoid the white keyboard overlay.
- Centered the Settings toolbar title.

## Orbit 0.2.3

- Main drawer footer actions are now a bottom icon-only bar.
- Plus sheet keeps the file/image square buttons and places context/speed/cache lines below them; empty data shows zero.
- Removed the gray chat input hint.

## Orbit 0.2.4

- Plus sheet: file/photo buttons restored and always visible; prefill+decode replaced by one average-token line at the bottom.
- Settings restyled toward HyperOS 4 soft glass: gradient canvas, translucent cards, larger radii, glass tab bar, centered title.
- Removed empty card/header gaps in Settings categories.

## Orbit 0.2.5

- Settings visual style returned to the Material 3 white-card layout.
- Orbit Screen Assistance switch row aligned with other settings.
- Added Theme: default, follow phone wallpaper (Material You), or custom seed color.

## Orbit 0.2.6

- Conversation search now opens a full-screen Search Activity instead of a bottom sheet.

## Orbit 0.2.7

- Text composer remains enabled during generation so the next message can be typed and queued.

## Orbit 0.2.8

- Send button no longer blocks while busy; next message enters the queue.
- Composer stays enabled during system prompt processing too.

## Orbit 0.2.9

- Default theme input bar colors restored to the previous static white/gray resources.

## Orbit 0.3.0

- Input bar redesigned as a large rounded composer: text on top, deep-thinking/web-search pills and plus/send controls on the bottom row.
- Replaced deep-thinking and web-search icons with atom and globe icons.

## Orbit 0.3.1

- Chat canvas, top bar and input area background set to pure white.

## Orbit 0.4.0

- Fixed calendar ISO dates without seconds and reject unparseable times.
- Parallelized consent-free multi-tool rounds; image/device read-only tools auto-allow.
- Added image_search (Wikimedia Commons) that sends found images into chat.
- Added custom HTTP plugin tools with JSON editor.
- Added device_status tool.

## Orbit 0.4.1

- Added explicit Image search switch and device_status/image_search tools.
- Added Thinking depth selector (Off/Low/High/Max) in the plus sheet.
- Custom HTTP plugin editor remains under Agent Tools.

## Orbit 0.5.0

- Added a Plugins settings category between Phone Control and Diagnostics.
- Moved Agent Tools and Linux Terminal into Plugins.
- Added local JavaScript plugin tools via Rhino (JSON code editor); tool-level, not DSH Go native UI plugins.
- Image search timeouts shortened and downloads parallelized.

## Orbit 0.5.1

- Image search now tries Bing image search first, falls back to Wikimedia Commons, and uses shorter timeouts.
- About page appends the upstream MobiInfer version v0.5.16.1.

## Orbit 0.5.2

- Merged HTTP/JS plugin editors into one Custom Plugins button with JSON file import.
- About page appends 基于MobiInfer（v0.5.16.1）.

## Orbit 0.5.3

- Added experimental File Tools (default off): workspace list/read/write/append/mkdir/delete.

## Orbit 0.5.4

- Added workspace path setting in Plugins and FULL/WORKSPACE file permission mode in More.
- Full mode requests Android All files access.
- Larger thinking/web-search icons and toggle scale animation.

## Orbit 0.5.6

- Added an opt-in Unrestricted mode in the Plugins page: tool calls skip interactive confirmations.

## Orbit 0.5.7

- Fixed chat canvas staying white in dark mode by using the theme background color instead of a hard-coded white.
