# Prebuilt native libraries

The v0.5.16.1 arm64-v8a native libraries are too large to keep in the git tree.
They are attached to the v0.0.1 GitHub Release as:

    prebuilt-jni-v0.5.16.1.zip

Download and extract it so the files land in `prebuilt-jni/arm64-v8a/`, then
build with `-PmobiPrebuiltJniDir=<repo>/prebuilt-jni`. See `../BUILDING_ORBIT.md`.

The binaries are the unmodified official v0.5.16.1 libraries. Keep
`THIRD_PARTY_NOTICES.md` and license texts when redistributing; check the
Qualcomm/Hexagon runtime terms for the HTP binaries.
