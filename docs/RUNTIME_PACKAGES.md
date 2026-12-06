# External runtime package format

Winlator's built-in Wine remains the default and fallback runtime. Optional x86_64 runtime archives are stored outside the APK.

## Directory layout

```text
<installed-wine-dir>/runtimes/
  wine-11-x86_64.tzst
  wine-11.runtime.properties
```

## Metadata

Each package has a sibling `.runtime.properties` file:

```properties
id=wine-11-x86_64
name=Wine 11 (x86_64)
type=WINE
architecture=x86_64
package=wine-11-x86_64.tzst
sha256=<64-character SHA-256 digest>
```

Supported descriptor types are `WINE`, `PROTON`, and `GE_PROTON`. The catalog accepts only `x86_64` packages. Package filenames must be simple `.tzst` filenames in the runtime directory, and the SHA-256 digest must match before a package is listed.

## Installer status

`RuntimePackageInstaller` now provides a separate installation path for standalone `WINE` packages. It rechecks SHA-256 before extraction, stages the package, rejects path traversal, absolute paths, hard links and special tar entries, defers symbolic-link creation until regular files are extracted, validates that the package contains a 64-bit Wine executable and a non-empty runtime-generated `container-pattern.tzst`, and only then activates the installed directory.

The standalone Wine installer rejects `PROTON` and `GE_PROTON` descriptors. Proton WCP packages use the separate `ProtonPackageInstaller` path and are stored under `runtimes/opt/<id>`. The expected archive layout is either `bin/wine` or `bin/wine64` at the archive root, or inside one top-level directory.

## Container selection persistence

Containers persist an optional `runtimeId` field. Existing container files without this field are interpreted as `builtin-wine`, so their existing `wineVersion` behavior is unchanged. Duplicating a container copies its runtime selection. If a saved external runtime id is not present or fails validation, the catalog resolver safely returns built-in Wine.

**Integration status:** The container settings screen lists installed standalone `WINE` runtimes and validated Proton WCP runtimes. Wine containers use their matching `container-pattern.tzst`; Proton containers use the WCP `prefixPack.txz` and copy the runtime PE DLLs into the generated prefix. At launch, RootFS resolves the selected runtime, `ProtonLaunchAdapter` validates the matching prefix and sets the Proton runtime's Wine loader, wineserver, DLL search paths, and Box64 library paths. The built-in Wine launch path remains unchanged. The adapter uses the WCP's x86_64 `bin/wine`/`bin/wine64` entrypoint rather than treating the Proton directory as a drop-in Wine package.

## Manual package import

The runtime picker has an import button for standalone `.tzst` Wine packages. Select a package in Android's document picker; the app copies it into its private runtime directory, derives an identifier and display name from the filename, computes SHA-256 locally, and creates the matching `.runtime.properties` file. The regular installer then verifies the checksum and archive contents before activating the runtime. Reopen the container creation screen after import to refresh the runtime list.

Import accepts standalone Wine `.tzst` archives and the pinned x86_64 Proton `.wcp` package. Proton import verifies the pinned SHA-256, WCP profile, runtime entrypoint, and nested prefix archive before activation.


## Runtime-specific prefix templates

An external Wine runtime is launchable only when its installed directory contains
`container-pattern.tzst`. The template must be generated with the same Wine runtime
and packaged beside its `bin/` directory. Container creation extracts this template
instead of the built-in Winlator pattern. This prevents creating a prefix with one
Wine build and immediately running it with another. For external runtimes, selecting
a separate legacy `wineVersion` is rejected; use the runtime package's own template.
GE-Proton remains unavailable until its package format, prefix workflow, and launch adapter are implemented.
