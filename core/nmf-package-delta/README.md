# NMF Package Delta (beta)

Two flows:

- Delta generation, on ground: delta = new package - old package.
- Package generation, on board: new package = old package + delta.

The delta generation is the goal `generate-delta-package` of the `nmf-package-maven-plugin`.
It takes each package as a file, or as the Maven coordinates of a released version, and works for a package of any plugin.
It ends with a verification step: it regenerates a package from the old package and the delta, and compares it byte by byte with the new package.
If the two are not identical, the delta generation fails and gives no delta.

On board, the Supervisor MC action `package.generate-from-delta` runs the package generation.
Its only argument is the delta file name: the old package is found from the metadata of the delta.
The delta carries the SHA-256 of the old and of the new package.
The action refuses an old package that does not match, and keeps the generated package only if it matches.
The old package must still be on board: the package itself, or the files that were installed from it.
A generated filesystem has the factory version of the NMF and of the mission software as packages, in its packages folder.
The one of the NMF is the official package, so the official deltas can be used with it.
The generated package is in the packages folder, with the name that the package has on ground.
If it is there already, the action fails before it generates anything.
Only a `-SNAPSHOT` version is replaced, as it is not final.
A failure leaves the packages folder as it was.
Only if the computer restarts or loses its power during the package generation, an unfinished file with the suffix `.part` stays there.
It is never listed as a package, and the next generation of the same package replaces it.
A package of any type can be generated, and is then installed as any other package.

## Delta

Three levels:

1. Files: a file of the new package that is in the old package is copied from it.
2. JAR entries: for any other JAR, its entries that are in the old package are copied from it.
   An entry that changed in part is rebuilt from the old one (B, below), so only the differences are carried.
3. Blocks: for any other large file, such as the weights of a partly retrained AI model, its blocks that are in the old package are copied from it, and only the others are carried.

An AI model that was trained further can have a small change in every weight.
Each of its files is then one copy of the old file, with corrections (see Encoding).
A model that was trained from scratch is carried almost whole, since its weights have nothing in common with the old ones.

How much a delta saves depends on the training, as [Benchmark_Results.md](Benchmark_Results.md) shows for public models.
The delta of a model is small if most of its layers are frozen when it is trained again.

Files and entries are matched by content, never by name: a version changes the names of folders and JARs.
For example, from 5.0 to 5.1 each API JAR differs in only 3 to 7 entries (1 to 7 KB of 58 to 286 KB).
Across a major version the APIs change, so the NMF JARs are carried almost whole.
The unchanged JARs are still copied: from 5.1 to 6.0, `sqlite-jdbc` is 14.3 of the 16.5 MB.

The delta file is a package of type `delta`.
Its name is the name of the package that it generates, and its version is `<old version>-to-<new version>`.
For example, `nmf-6.1-to-6.2.nmfpack` generates `nmf-6.2.nmfpack` from `nmf-6.1.nmfpack`.
Its metadata holds the old and the new version as separate fields, since a version can contain `-` (such as `6.1-SNAPSHOT`).
Levels 2 and 3 may be merged later, since a generic encoder also finds unchanged JAR entries as identical bytes.

## Encoding

The differences between an old and a new content are written in one of three encodings:

- `NMF`: the new content is built from new bytes, bytes copied from the old content, and corrections of some of the copied bytes.
  When a library is compiled again, many single bytes change, such as addresses, and the bytes around them stay the same.
  A correction is then smaller than another copy.
  The idea comes from bsdiff (Colin Percival, 2003).
- `PREDICTED`: the same as `NMF`, but each value is predicted from the ones before it and from the old content.
  A value that was predicted well takes less than one bit (arithmetic coding).
  The idea comes from the PAQ compressors (Matt Mahoney, 2002).
  It makes the smallest delta, but the package generation takes several times longer and about 20 MB more memory.
- `VCDIFF` (RFC 3284): the new content is built from new bytes and copied bytes only.

All are implemented in the NMF itself, without an external dependency.
On ground, the encoding is selected with the effort (see Options).
The delta says which one it has, and the Supervisor accepts the ones that belong to an effort: `NMF` and `PREDICTED`.

`VCDIFF` cannot be selected, and the Supervisor refuses a delta that has it.
Its deltas are larger than the ones of `NMF`, and the package generation takes about as long.
Its code stays, because the benchmark and the tests compare the other encodings with it.
A later version can still offer it, without a change of the format.

## Package structure

The delta carries the zip headers of the new package as bytes, so the board writes them as given.
The data of each file is generated in one of two ways:

- A, copy: the bytes of the file, as stored in the package, are built from bytes of the old package and new bytes, so the board only copies.
- B, rebuild: the decompressed content of the file is built from the decompressed old package and new bytes, then the board compresses it.

B is for a compressed file that changed in part: A cannot match it past the first change, since compressed bytes differ from there on.

The beta implements both, and a delta can use A, B, or the smaller of the two for each file (A+B).
With A+B, a file of the package itself is only copied (A) if it cannot be rebuilt.
A copy needs the file as the old package stores it, and an installed file has only its content.

A file can only be rebuilt if the NMF compression gives the same bytes as the tool that compressed it.
This is so for the JARs that Maven builds, since the NMF compression gives the same bytes as the usual zlib.
The delta generation tries every compression level, and copies the file if none fits.

## Compression

The default compression implementation (`java.util.zip`) cannot be used, because its output is not deterministic across machines.
It uses the zlib that the JDK was built with, and two zlib versions or implementations (such as zlib and zlib-ng) can give different bytes for the same file and settings.
The board must regenerate the exact package, so ground and board use the same pure-Java compression implementation of the NMF.
It is written after the algorithm of zlib, and gives the same bytes as zlib for every level.
Pure-Java code gives the same bytes on every JVM and processor, so the output only changes if the NMF code changes.
Once released, the output must not change: a test compresses a fixed input and checks the SHA-256 of the result.
Bandwidth matters more than the time to generate a package.

The builder of NMF Packages uses this compression too, so a package has the same bytes on every machine that builds it.
JAR files are not compressed again: a package stores them as they are.
Compressing them again makes a package only about 1.4% smaller and does not change the size of a delta, but the package generation takes longer.

## Use

On ground, for example:

```
mvn int.esa.nmf.core:nmf-package-maven-plugin:<version>:generate-delta-package \
    -Dgenerate-delta-package.oldPackage=int.esa.nmf.core:nmf-core-package:nmfpack:<old version> \
    -Dgenerate-delta-package.newPackage=<file or Maven coordinates> \
    -Dgenerate-delta-package.outputDirectory=<folder>
```

On board:

1. Upload the delta to the packages folder.
2. Run the Supervisor action `package.generate-from-delta` with the file name of the delta.
3. Install the generated package with the Package Management service.

## Options

The option `effort` of the goal says how much work goes into a small delta.
Each level has one encoding:

| `effort` | Encoding | NMF version on board |
|---|---|---|
| `normal` (the default) | `NMF` | 6.1 or later |
| `high` | `PREDICTED` | 6.1 or later |

With `high`, the delta is smaller, but the package generation on board takes several times longer and more memory.
Check that the computer of the spacecraft can do it before `high` is used.

A level keeps its encoding in every later version of the NMF.
So a spacecraft can always read the deltas of the levels that its NMF had at launch.
A new encoding gets a new level: `low` is free for a faster one, and `max` for a stronger one.

The other options are experimental.
They exist to compare the mechanisms during the beta, and a later version may remove them.
The goal has three, for the delta.
The board can read a delta that was generated with any of them.

| Option | Values | Default |
|---|---|---|
| `method` | `COPY` (A), `REBUILD` (B), `SMALLEST` (A+B) | `SMALLEST` |
| `corrections` | `true`, `false` | `true` |
| `shortestCopy` | the shortest copy to look for, from 4 bytes on | `8` |

The Supervisor has three, as Java system properties that start with `esa.mo.nmf.packagemanager.delta.`.
The generated package is the same with all of them.
Only `java` depends on the machine: if its zlib gives other bytes, the generated package is refused.

| Property | Values | Default |
|---|---|---|
| `compression` | `nmf`, `java` (`java.util.zip`) | `nmf` |
| `oldContent` | `file`, `mapped-file`, `memory` | `file` |
| `oldPackage` | `package`, `installed-files`, `auto` (the installed files if the package is not there) | `auto` |

The class `PackageDeltaBenchmark` in `testbeds/testbed-performance` compares them all, and the three encodings.
Its results on a Raspberry Pi, what they mean for each option, and how to repeat the benchmark are in [Benchmark_Results.md](Benchmark_Results.md).

## Format of the delta file

The metadata has these fields, next to the ones of any package:

| Field | Content |
|---|---|
| `pack.delta.format` | version of the format; the board refuses a version that it does not know |
| `pack.delta.package-type` | type of the generated package |
| `pack.delta.old.version`, `pack.delta.old.sha256` | the old package |
| `pack.delta.new.version`, `pack.delta.new.sha256`, `pack.delta.new.size` | the generated package |

The folder `delta` has the data, in several files that are read side by side.
Data of the same kind compresses better together.

| File | Content |
|---|---|
| `structure` | what each file and each JAR entry of the new package is generated from |
| `steps` | `NMF` encoding: how many bytes are new, how many are copied, and from where |
| `new-bytes` | `NMF` encoding: the new bytes |
| `correction-gaps`, `correction-values` | `NMF` encoding: how far the corrections are apart, and their values |
| `predicted` | `PREDICTED` encoding: all that the `NMF` encoding has in several files |
| `vcdiff` | `VCDIFF` encoding: one VCDIFF delta after the other |

The numbers in these files have 7 bits in each byte, the lowest first, and the highest bit is set in every byte but the last one.
The `structure` file has:

1. The encoding: 0 for `NMF`, 2 for `PREDICTED`, and 1 for `VCDIFF`, which the Supervisor refuses.
2. The paths of the old files that are used.
3. The zip headers of the new package, which are all its bytes that are not the data of a file.
4. For each file of the new package: the length of the headers before its data, its kind, and what the kind needs.

| Kind | Data of the file | Followed by |
|---|---|---|
| 0 | the same as an old file | the old file, its compression level plus 1 (0 for none), and whether the old package stores the same bytes |
| 1 | a JAR, entry by entry | the compression level, the source and the length of its headers, and its entries |
| 2 | its content is rebuilt (B) | the compression level, the source, and the length |
| 3 | its stored bytes are rebuilt (A) | the source, and the length |

An entry of a JAR has kind 0 (the same as an old entry), 1 (rebuilt, B) or 2 (rebuilt from stored bytes, A).
A source is an entry of an old JAR, the headers of an old JAR (entry 0), or an old file of another type (entry 0).

The format can change until a version of the NMF is released with it.
From then on, a spacecraft can only read the versions of the format that its Supervisor knows.
`ReleasedDeltasTest` in `nmf-core` reads stored deltas of every effort, so that a later version of the NMF can still read them.

## Tests

The tests that take longer are in `testbeds/testbed-nmf-packages`, together with the other tests of NMF Packages that need a Supervisor.

## Changes for NMF 7.0

NMF 6.1 does not change the API of the MO services, so the first two changes wait for 7.0.
The decision on the experimental options waits for the experience with the beta.

### An operation instead of the MC action

The package generation on board becomes an operation of the Package Management service, for example `generateFromDelta`:

- It has the INVOKE pattern, as `install` has.
- It takes the file name of the delta.
- The acknowledgement says that the package generation starts: the delta is valid and supported, the old package is on board, and there is room for the new one.
- The response has the name and the SHA-256 of the generated package, which `install` takes next.
- The service declares its errors, for example that the old package is not on board, or that the new package exists already.
  With the action, ground only gets a text.
- Generating a package and installing it stay two separate steps.

If the contact with the spacecraft ends before the response, ground checks with `findPackage` whether the package was generated.
The package only gets its name when it is complete and verified.

The action `package.generate-from-delta` is then removed.
The update from 6.1 to 7.0 still needs the action, because the Supervisor of 6.1 generates that package.

### A type-specific field in `PackageContent`

`findPackage` returns a `PackageContent` for each package.
Its field `dependencies` is only for Apps, and it has no fields for the two versions of a delta.
A ground tool has to split them out of the version, such as `6.1-to-6.2`.

The new field `details` replaces `dependencies`, and has what only a package of that type has:

```
PackageContent
  name, version, type        as today
  details: PackageDetails    NULL if the type has no details, or if the file cannot be read

PackageDetails (abstract)
  AppPackageDetails
    dependencies             the list that PackageContent has today, empty if the App has none
  DeltaPackageDetails
    oldVersion               the version that has to be on board, such as 6.1
    newVersion               the version that is generated, such as 6.2
    packageType              the type of the package that is generated, such as NMF
```

- `type` stays, because `findPackage` filters by it, and most types have no details.
- `version` stays, and for a delta it is the version of the delta file.
- `packageType` is needed, because the `type` of a delta is `DELTA`.
- The metadata of the packages has all of this already, so only the API changes.

### Ground tools

- The CTT and the CLI tool get the new operation, and can show the details of a package.
- The MCP adapter gets the new operation without a change.
  It makes its tools from the operations of a service, and this one only takes a file name.
- The MCP adapter only supports MAL attributes and lists of them so far.
  It needs support for composites and enumerations, so that `findPackage`, `install` and `update` work with it.

### Official deltas

`RELEASING.md` gets a step that generates the delta from the previous release of the NMF, and attaches it to the GitHub release.

### Experimental options

It has to be decided which of the experimental options stay (see Options).
[Benchmark_Results.md](Benchmark_Results.md#recommendations-for-nmf-70) has a recommendation for each of them.
