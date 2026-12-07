# Modular runtime component management

## Design boundary

The Android APK contains the registry, manifest validator, UI/installer integration and small bootstrap code. Large Wine, Box64 and graphics payloads remain external. Existing Winlator installers remain responsible for extracting their native package formats; the component registry does not reinterpret WCP as TZST or overwrite RootFS paths.

## Component directory layout

```text
files/
  runtime-components/
    packages/                 # downloaded or user-selected archives
    manifests/                # immutable manifest per component version
    versions/<id>/<version>/  # installed, immutable payload
    active-components.json    # active and previous version pointers
```

A type-specific installer must finish extraction and validate its payload before calling `registerInstalled`. It must install into the exact `versions/<id>/<version>` directory. The registry verifies package SHA-256, ABI and GPU compatibility before storing the manifest.

## Manifest schema

```json
{
  "id": "box64",
  "name": "Box64",
  "version": "0.4.4",
  "type": "BOX64",
  "hostAbi": "arm64-v8a",
  "guestAbi": "x86_64",
  "package": "box64-0.4.4-arm64-v8a.tzst",
  "sha256": "<64 hex characters>",
  "dependencies": [],
  "gpuVendors": []
}
```

Supported types: `WINE`, `BOX64`, `VULKAN_DRIVER`, `OPENGL_DRIVER`, `DXVK`, `VKD3D`, `WINED3D`, `AUDIO`.

ABI rules:
- `hostAbi` describes Android-side ELF binaries: currently `arm64-v8a` for native components on this build.
- `guestAbi` describes Windows/Linux guest payloads translated by Box64: `x86_64`.
- `all` is permitted only for architecture-independent data.
- Never install an ARM64EC package as an x86_64 Box64 runtime.
- Turnip is Adreno-specific; do not declare it compatible with Mali. Vortek/Gladio and other drivers must use their own capability and vendor validation.

Dependencies use exact pins, for example `["box64@0.4.4"]`. A component is activated only if every dependency is already active at the exact version. GPU allow-list values are normalized lowercase vendor identifiers such as `adreno` or `mali`.

## Install, activate, update and rollback

1. Obtain a package from the official Winlator component source or a local Android document picker.
2. Parse the manifest and reject unknown types, invalid IDs, invalid ABI declarations, malformed SHA-256 and unsafe filenames.
3. Verify the package checksum before extraction.
4. Use the existing type-specific installer (Wine TZST, Proton WCP, Box64, graphics driver or DX wrapper). Extract to a new immutable version directory; never extract over the active version.
5. Validate entry points and ELF machine/ABI for the specific component.
6. Register the installed version only after the installer reports success.
7. Validate exact dependency pins and GPU compatibility.
8. Activate at a safe lifecycle boundary. Activation/rollback is blocked while a game session is active.
9. Keep the previous version. Rollback switches the active pointer; it does not delete either payload.

The active index is written through a synced temporary file and same-directory rename with backup restoration on failure. Package installation and extraction are intentionally not performed by the registry itself.

## Compatibility and migration

Existing containers keep their current `runtimeId`, `wineVersion`, Box64 and graphics selections. Missing external versions must continue to fall back to the official built-in behavior; do not rewrite container selections automatically. Wine runtime changes must preserve the runtime-specific prefix template requirement. Graphics changes must be validated against GPU vendor/extensions, not merely Vulkan API version.

## Failure handling

- Checksum mismatch: reject package; active pointer is unchanged.
- ABI/GPU mismatch: reject before registration.
- Missing dependency: reject activation.
- Extraction/validation failure: remove only the new staging directory; preserve active and previous versions.
- Registry write failure: restore the previous state file.
- Active game/container: defer activation or rollback; never replace loaded files.
- Low storage: fail without deleting old runtime versions automatically.

## Important integration note

The registry and manifest contract are a control plane. Each component family still needs a concrete installer adapter and launch-path resolver before it can be switched at runtime. Do not route Box64 or graphics payloads through the Wine installer. Keep the existing Official Winlator component installation and fallback paths until each adapter is covered by tests and device validation.
