# NMF Package Delta (beta)

Two flows:

- Delta generation, on ground: delta = new package - old package.
- Package generation, on board: new package = old package + delta.

The delta generation is a goal of the `nmf-package-maven-plugin`.
It takes the old package as a file, or as the Maven coordinates of a released version, and works for a package of any plugin.
It ends with a verification step: it regenerates a package from the old package and the delta, and compares it byte by byte with the new package.
If the two are not identical, the delta generation fails and gives no delta.

On board, the Supervisor MC action `package.generate-from-delta` runs the package generation.
Its only argument is the delta file name: the old package is found from the metadata of the delta.
The delta carries the SHA-256 of the old and of the new package.
The action refuses an old package that does not match, and keeps the generated package only if it matches.
The old package must still be on board.
A package of any type can be generated, and is then installed as any other package.

## Delta

Three levels:

1. Files: a file of the new package that is in the old package is copied from it.
2. JAR entries: for any other JAR, its entries that are in the old package are copied from it.
   An entry that changed in part is rebuilt from the old one (B, below), so only the differences are carried.
3. Blocks: for any other large file, such as the weights of a partly retrained AI model, its blocks that are in the old package are copied from it, and only the others are carried.

A fully retrained AI model is carried almost whole, since nearly all its weights change.

Files and entries are matched by content, never by name: a version changes the names of folders and JARs.
For example, from 5.0 to 5.1 each API JAR differs in only 3 to 7 entries (1 to 7 KB of 58 to 286 KB).
Across a major version the APIs change, so the NMF JARs are carried almost whole.
The unchanged JARs are still copied: from 5.1 to 6.0, `sqlite-jdbc` is 14.3 of the 16.5 MB.

The delta file is a package of type `delta`.
Its name is the name of the package that it generates, and its version is `<old version>-to-<new version>`.
For example, `nmf-6.0-to-6.1.nmfpack` generates `nmf-6.1.nmfpack` from `nmf-6.0.nmfpack`.
Its metadata holds the old and the new version as separate fields, since a version can contain `-` (such as `6.1-SNAPSHOT`).
The delta can be encoded as VCDIFF (RFC 3284) or in a format close to it.
The encoding is implemented in the NMF itself (VCDIFF or a variant), not taken as an external dependency.
Existing open-source code, such as vcdiff-java (Apache 2.0), may be the starting point.
Levels 2 and 3 may be merged later, since a generic encoder also finds unchanged JAR entries as identical bytes.

## Package structure

The delta carries the zip headers of the new package as bytes, so the board writes them as given.
The data of each file is generated in one of two ways:

- A, copy: the bytes of the file, as stored in the package, are built from bytes of the old package and new bytes, so the board only copies.
- B, rebuild: the decompressed content of the file is built from the decompressed old package and new bytes, then the board compresses it.

B is for a compressed file that changed in part: A cannot match it past the first change, since compressed bytes differ from there on.

The beta implements both.
Whether deltas use A, B, or both chosen per file (A+B) is decided after trying them out.

## Compression

The default compression implementation (`java.util.zip`) cannot be used, because its output is not deterministic across machines.
It uses the zlib that the JDK was built with, and two zlib versions or implementations (such as zlib and zlib-ng) can give different bytes for the same file and settings.
The board must regenerate the exact package, so ground and board use the same pure-Java compression implementation of the NMF.
JZlib (BSD) may be the starting point for it.
Pure-Java code gives the same bytes on every JVM and processor, so the output only changes if the NMF code changes.
Once released, the output must not change: a test compresses a fixed input and checks the SHA-256 of the result.
Bandwidth matters more than the time to generate a package.

## To do later

- On a Raspberry Pi, benchmark the NMF pure-Java compression implementation against the `java.util.zip` one.
- Decide whether JAR files are compressed again by the NMF compression implementation (a2e4b99d1 stores them), which saves about 1.4%.
- On a Raspberry Pi, compare generating a package with the old content in memory, in a memory-mapped file, and in a plain file.
  The delta reads the old content at any position, so it must stay reachable during the generation.
  If the file is only a little slower, the memory option can be dropped.
