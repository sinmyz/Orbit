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

## Orbit v0.0.3

- Fixed double leading `v` in the drawer version label.
- Recategorised the Parameters & Diagnostics page; performance and diagnostics are separate groups.
- Added a settings button to the chat toolbar.
- Added the "Direct Work Assistant" built-in role preset.
