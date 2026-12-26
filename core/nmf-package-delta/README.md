# NMF Package Delta (beta)

Two flows:

- Delta generation, on ground: delta = new package - old package.
- Package generation, on board: new package = old package + delta.

The delta generation ends with a verification step: it regenerates a package from the old package and the delta, and compares it with the new package.
If the two are not identical, the delta generation fails and gives no delta.
On board, a Supervisor MC action runs the package generation.
The new package is byte-identical to the ground one (same SHA-256), and is then installed as any other package.

## Delta

Three levels:

1. Files: a file of the new package that is in the old package is copied from it.
2. JAR entries: for any other JAR, its entries that are in the old package are copied from it, and only the others are carried.
3. Blocks: for any other large file, such as the weights of a partly retrained AI model, its blocks that are in the old package are copied from it, and only the others are carried.

Files and entries are matched by content, never by name: a version changes the names of folders and JARs.
For example, from 5.0 to 5.1 each API JAR differs in only 3 to 7 entries (1 to 7 KB of 58 to 286 KB).
Across a major version the APIs change, so the NMF JARs are carried almost whole.
The unchanged JARs are still copied: from 5.1 to 6.0, `sqlite-jdbc` is 14.3 of the 16.5 MB.

The delta file is a package of type `delta`.

## Compression

The default compressor (`java.util.zip`) cannot be used, because its output is not deterministic across machines.
It uses the zlib that the JDK was built with, and two zlib versions or implementations (such as zlib and zlib-ng) can give different bytes for the same file and settings.
The board must regenerate the exact package, so ground and board use the same pure-Java compressor of the NMF.
Bandwidth matters more than the time to generate a package.

## Open points

- Ground entry point: a plugin goal, a CLI command, or both?
- The name of the MC action, and the property that enables it.
- Are JAR files compressed again by the NMF compressor (a2e4b99d1 stores them)?

## To do later

- On a Raspberry Pi, benchmark the NMF pure-Java compressor against the `java.util.zip` one.
