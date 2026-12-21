# CMS integration patches

This repository currently builds the Android Player. The Windows CMS server source from `EXE.zip` is not part of the root Android Gradle project.

## Cache telemetry integration

`geckotouch-cms-cache-telemetry.patch` is a unified patch for the matching `server.js`, `player.html`, and `admin.html` from the 2026-12-20 CMS source archive.

The easiest installation method is to use the companion ZIP from the ChatGPT conversation and replace those three source files in the CMS source directory after making a backup. For a Git-managed CMS source tree, copy the `.patch` file to that tree and run:

```bash
git apply geckotouch-cms-cache-telemetry.patch
```

The patch connects the WebView page to `GeckoNativeVideo.reportConfig`, validates the current Media3 video-cache report in the server, and updates admin labels so video-cache coverage is not presented as full offline readiness.

It does not include fonts, installers, executables, Node runtime assets, or user data.