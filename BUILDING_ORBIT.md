# Building Orbit

This repository contains the Orbit Android client and the upstream inference
engine as a git submodule pinned to `IPADS-SAI/Mobiinfer-Android` v0.5.16.1.

## App build with prebuilt native libraries (no Hexagon SDK needed)

The official v0.5.16.1 native libraries are attached to the GitHub Release as
`prebuilt-jni-v0.5.16.1.zip` (they are too large for the git tree). Extract it
into `prebuilt-jni/arm64-v8a/`. They are the unmodified official binaries and
are redistributed under the upstream notices; see `THIRD_PARTY_NOTICES.md`.

```bash
git submodule update --init --depth 1 engine   # optional for this mode
cd MobiInfer-Android
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
gradle :app:assembleRelease \
  -PmobiPrebuiltJniDir=$PWD/../prebuilt-jni \
  -PmobiNdkVersion=28.2.13676358
```

The release APK must be signed with the same certificate as earlier Orbit
builds. Do not publish a signing keystore or its passwords.

## Engine source

For a native source build, fetch the pinned engine submodule:

```bash
git submodule update --init --depth 1 engine
```

The client CMake file defaults to `<repo>/engine`; you can override it with
`-DLLAMA_SRC=...`. A native build additionally needs the Qualcomm Hexagon SDK
and its toolchain, as described in the upstream README.

## License

Orbit is a non-commercial public fork. The Android app is under Apache 2.0 plus
additional commercial-use terms in `LICENSE`; the inference engine is MIT.
Commercial use requires a separate written agreement with the copyright holder.
Keep `LICENSE`, `THIRD_PARTY_NOTICES.md`, and all license texts.
