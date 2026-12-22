# Design notes

Why the plugin behaves as it does. For installation and use, see the
[README](../README.md).

## The format layer

`format/` has no IntelliJ dependency and brings its own small JSON reader. The
promise of CSIQ is that a capture is interpretable by someone who has only the
file and the specification, and a reader with a dependency list does not keep
that promise. `./gradlew formatJar` builds the layer on its own.

[`docs/CSIQ-format-v1.md` in csid](https://github.com/Sibyx/csid/blob/main/docs/CSIQ-format-v1.md)
is authoritative. Where this reader and that document disagree, this reader is
the bug.

**Compression is separate from content.** The specification compresses the file
and never the format. The codec is decided from the first bytes, and the payload
is sniffed again after expansion. When the name and the bytes disagree, the
bytes win and the editor says so.

| Codec     | Extensions       | Decoder          |
|-----------|------------------|------------------|
| zstd      | `.zst`, `.zstd`  | zstd-jni         |
| gzip      | `.gz`, `.gzip`   | commons-compress |
| xz        | `.xz`            | commons-compress + xz |
| bzip2     | `.bz2`, `.bzip2` | commons-compress |
| lz4 frame | `.lz4`           | commons-compress |
| lzma      | `.lzma`          | commons-compress |

The decoders are bundled. The IDE ships them too, but a platform library is not
part of the plugin API and can go away between releases.

## The session directory

The archive stores one directory per capture session. `metadata.json` beside the
capture supplies what the capture cannot:

1. **The monitor width of a `capture.raw`.** The driver header has no width field.
2. **The real lifecycle.** A container written before csid 0.2.0 embeds
   `status: capturing` forever.
3. **A cross-check.** `summary.records` against the records this reader finds. A
   mismatch is what a half-uploaded object looks like.

## Sensing labels

A record can carry a `SENSING` label (TLV `0x30`, csid 0.5.0 and later): the
802.11bf-shaped measurement it belongs to. A label of an unknown version, or one
shorter than 24 bytes, is skipped and the record stays valid.

A record *without* a label is only "not a sensing frame" when the session block
says so. The Session view applies the specification's table:

| `sensing_labels` in the session block | An unlabelled record is |
|---|---|
| present, no `error` | not a sensing frame |
| present, with `error` | unknown: the join did not run |
| claims labels, but no record has one | unknown: for example, an older `csid export` dropped them |
| absent | unknown: the writer did not label |

The embedded block outranks `metadata.json` here, the reverse of the lifecycle
rule. A re-export rewrites the container and never the sidecar. A `capture.raw`
never carries labels.

## The time axis

The rule comes from the specification: analyse on `ftm`, anchor the wall clock
on `unix_ts_ns`. The anchor is the first record's `unix_ts_ns`, or `started_at`
from `metadata.json` when the records carry none. Every offset after it comes
from the 320 MHz baseband clock, which an NTP step cannot move. With no anchor,
only the elapsed axis is offered.

Tick labels are read from the record under each tick and never interpolated.
Overview columns are spaced by byte position, so time is not linear in x.

The two clocks are also compared. Oscillator drift measures in milliseconds. A
disagreement above half a second is raised in the status bar, because it is what
an NTP step during the capture looks like.

`MONO_US` is a firmware timer that starts with the interface, or with the access
point's BSS on a link. It is not the host's `CLOCK_MONOTONIC`. Its absence marks
the capturing node's own transmission.

## The waterfall

A legacy frame carries 52 subcarriers, an HT frame 56 and an HE20 frame 242, and
an ambient channel interleaves them. The view keeps one image per tone count and
draws the other records as hatched gaps. It does not interpolate, which would
invent subcarriers. It does not paint a gap as a low amplitude, because missing
data is not a weak signal.

## The impulse response

The panel prints the ratio of early to late tap energy. A real channel puts its
energy at early delays: the correct coefficient order measures about 21 on this
hardware, and the swapped order about 0.5. A ratio below one is drawn in red.
This is the one defect that amplitude cannot show.

## Remote files

All reads go through `VirtualFile`, so a capture on S3, HDFS or SFTP opens like
a local one once Big Data Tools or Remote File Systems mounts it. The plugin
depends on neither. `VirtualFileByteSource` holds three rules:

1. It never calls `contentsToByteArray`, which the platform refuses above about
   20 MB.
2. It turns a virtual file into a path only when the file is local.
3. It states whether seeking is cheap, and every reader has a sequential path.

Indexing costs one pass, so one request. A remote capture is copied into a local
cache first, and a compressed one is always expanded there.

## Colour

- **Chains** are categorical: blue, orange, aqua, in fixed order. Checked for
  colour-vision separation in light and dark: worst dE 9.2 and 9.4.
- **Amplitude** is sequential: Viridis by default, Magma and grey as options. All
  three are monotonic in lightness.
- **Status colours** are reserved, and every status is also written in words.
- **Identity** never rests on colour alone. A chain with no measurement is dashed
  and named.

## Measured

Measured in September 2026 with version 0.1.0.

| Fact | Value |
|---|---|
| Index pass, 604 MB local capture | 1,128,956 records in 886 ms |
| Record count against the Python reference reader | identical |
| A real `capture.csiq.zst` from S3 | 3.09 MB expands to 8.20 MB, 9,987 records |
| That capture against its `metadata.json` | 9,987 claimed, 9,987 found |
| Clock disagreement, 180 s capture | 2 ms |
| Clock disagreement, 43,200 s capture | 56 ms, about 1 ppm |
| Largest record gap, both | 0.8 s and 2.0 s, against a 13.42 s wrap |

The index costs 65 bytes per record (the sum of its columns), so about 73 MB for
the largest capture above. CSI matrices are decoded, used for the overview and
dropped.

## Tests

No test needs a running IDE.

| Test | Checks |
|---|---|
| `CsiqParityTest` | every field against the Python reference reader, on 24 real records |
| `SensingTest` | the `SENSING` label against the Python reader, and the absence table |
| `EnvelopeTest` | codec detection, and names that lie about their codec |
| `SessionSidecarTest` | a real `metadata.json`, bystander MACs replaced by `00:00:5e:00:53:xx` |
| `RemoteVirtualFileTest` | one forward-only pass over a fake S3 file |
| `TimeAxisTest` | anchoring, unwrapping, zones |
| `PlotChromeTest`, `WaterfallImageTest` | painting, with PNGs in `build/reports/` |
| `ArchiveSessionTest` | a real session directory, when one is supplied |

Two environment variables bring in real data:

```bash
# a directory of .csiq files: renders the largest as a waterfall
CSIQ_TEST_CAPTURES=/path/to/captures ./gradlew test

# one archive session directory: indexes it and checks the record count
CSIQ_TEST_SESSION=/path/to/<session> ./gradlew test
```
