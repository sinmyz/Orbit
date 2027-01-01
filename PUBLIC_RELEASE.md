# Public non-commercial source release

This repository is a modified fork of **MobiInfer-Android**.

- Upstream copyright: Copyright 2026 Erhu Feng.
- License: Apache License 2.0 **plus additional commercial-use terms**. The full
  text is in `LICENSE`. Non-commercial study, research, teaching, evaluation and
  redistribution are permitted under those terms. Commercial use requires a
  separate written agreement with the copyright holder; do not remove or weaken
  the additional terms.
- Do not describe this repository as unrestricted open source or commercially
  usable without that agreement.
- Keep this LICENSE, upstream attribution, and all third-party notices. The
  upstream repository's `THIRD_PARTY_NOTICES.md` and the MIT license for the
  llama.cpp/llama.cpp-omni engine must also be included when publishing.
- Do not publish signing keys, keystores, `local.properties`, build outputs, or
  model weights.

## This public fork's changes

- UI/brand: Orbit name and icon.
- Crash reporting: the original upload endpoint is removed/disabled; no crash
  prompt is shown and no report is sent.
- Update checking: no default manifest endpoint; the legacy upstream fallback is
  removed.
- Model downloads: still use the original HuggingFace/ModelScope provider URLs.
- All configuration/features remain, under the upstream license terms.

## Completed public-source additions

- `THIRD_PARTY_NOTICES.md` and the referenced `licenses/` texts are included.
- The official v0.5.16.1 native libraries are provided as the GitHub Release
  asset `prebuilt-jni-v0.5.16.1.zip` (not in the git tree due to size); see
  `BUILDING_ORBIT.md`.
- The upstream inference engine is a pinned git submodule at `engine`
  (`IPADS-SAI/Mobiinfer-Android` v0.5.16.1).
