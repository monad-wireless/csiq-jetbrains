# CSIQ for JetBrains IDEs

[![Build](https://github.com/monad-wireless/csiq-jetbrains/actions/workflows/build.yml/badge.svg)](https://github.com/monad-wireless/csiq-jetbrains/actions/workflows/build.yml)

Open Wi-Fi Channel State Information (CSI) captures in PyCharm, IntelliJ IDEA or
any other JetBrains IDE, and see them as plots instead of bytes.

![Waterfall view: amplitude over subcarrier and time for a 12-hour capture](docs/images/waterfall.png)

The plugin reads [CSIQ](https://github.com/Sibyx/csid/blob/main/docs/CSIQ-format-v1.md),
the container that [csid](https://github.com/Sibyx/csid) writes, and the raw
driver stream it is derived from. It is a viewer: it never changes a capture.

## Install

Requires a JetBrains IDE of version **2026.2 or later** (build 262).

1. Download `csiq-jetbrains-<version>.zip` from the
   [latest release](https://github.com/monad-wireless/csiq-jetbrains/releases/latest).
2. Open **Settings | Plugins**, click the gear, and choose **Install Plugin from
   Disk**.
3. Select the zip.

The plugin is not on the JetBrains Marketplace.

> **Upgrading from 0.1.0?** The plugin id changed from `io.monadcount.csiq` to
> `dev.dubec.monad.csiq`, so the IDE treats this as a different plugin. Uninstall
> the old one first.

## Use

Double-click a capture in the project view, or choose **File | Open CSI
Capture...**.

| File | Content |
|---|---|
| `*.csiq` | CSIQ container |
| `*.csiq.zst` | compressed container; gzip, xz, bzip2, lz4 and lzma also work |
| `capture.raw` | raw iax driver stream, matched by this exact name |

Keep `metadata.json` beside the capture. The plugin reads the monitor width,
the session details and the expected record count from it.

### Views

| View | Shows |
|---|---|
| **Waterfall** | amplitude over subcarrier and time. Ctrl-scroll zooms, double-click resets |
| **Spectrum** | amplitude and phase per subcarrier for one record, per chain |
| **Impulse response** | the channel impulse response, with a check on the coefficient order |
| **Records** | one row per record: clocks, RSSI, PHY, source MAC, and notes on unusual records |
| **Fields and bytes** | every field of one record, decoded and in hex |
| **Session** | capture health, radio setup, sensing labels and the full session metadata |

The toolbar selects the tone count, the chain, the time axis (wall clock,
elapsed or host clock), the colour map and the scale. The status bar names any
problem that changes how the data may be used, such as a truncated file or a
stepped host clock.

### Remote captures

Captures on S3, HDFS or SFTP open like local files when **Big Data Tools** or
**Remote File Systems** mounts the storage. Neither plugin is required. Set the
cache size under **Settings | Tools | CSI Captures**.

## Supported format

CSIQ container version 1, with every field type the specification defines as of
csid 0.10.0. That includes per-frame bandwidth, the kept driver header, node state
and 802.11bf-shaped sensing labels. The viewer skips a field it does not know and
lists it in **Fields and bytes**. It refuses other container versions, as the
specification requires.

## Limitations

- The files that csid writes beside a capture, such as `sensing.csv`,
  `link-rates.jsonl` and `bfi.bin`, are listed but not opened.
- Live csid streams are not supported. The plugin opens files only.
- A remote capture above the cache limit is streamed, so single-record reads are
  slow.

## Build

The build needs a **JDK 25**. The runtime inside an installed PyCharm qualifies
and is found automatically on macOS.

```bash
./gradlew runIde         # start a sandbox IDE with the plugin
./gradlew test           # run the tests
./gradlew buildPlugin    # build/distributions/csiq-jetbrains-<version>.zip
./gradlew verifyPlugin   # check binary compatibility with the IDE
./gradlew formatJar      # the format reader alone, without IntelliJ classes
```

The build compiles against `/Applications/PyCharm.app` when it exists. Otherwise
it downloads the version named in `gradle.properties`. To force the download, add
`-PplatformLocalPath=`.

```
src/main/kotlin/dev/dubec/monad/csiq/
  format/   the CSIQ reader, no IntelliJ dependency
  model/    record index, waterfall, capture health
  ide/      file access, caching, editor
  ide/ui/   the views
```

[docs/DESIGN.md](docs/DESIGN.md) explains the design decisions, the measurements
and the tests.

## Release

1. Set `pluginVersion` in `gradle.properties`.
2. Move the `[Unreleased]` entries in `CHANGELOG.md` under that version.
3. Merge, then push the tag `v<version>`.

GitHub Actions then builds, tests and verifies the plugin, and publishes the zip,
the format jar and the checksums. It refuses a tag that does not match
`pluginVersion`. A version with a suffix, such as `0.2.0-rc.1`, becomes a
pre-release.

## License

[MIT](LICENSE)
