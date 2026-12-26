# NMF Package Delta (beta)

Two flows:

- Delta generation, on ground: delta = new package - old package.
- Package generation, on board: new package = old package + delta.

The delta generation ends with a verification step: it regenerates a package from the old package and the delta, and compares it with the new package.
If the two are not identical, the delta generation fails and gives no delta.
On board, a Supervisor MC action runs the package generation.
The new package is byte-identical to the ground one (same SHA-256), and is then installed as any other package.

## Delta

Two levels:

1. Files: a file of the new package that is in the old package is copied from it.
2. JAR entries: for any other JAR, its entries that are in the old package are copied from it, and only the others are carried.

Files and entries are matched by content, never by name: a version changes the names of folders and JARs.
For example, from 5.0 to 5.1 each API JAR differs in only 3 to 7 entries (1 to 7 KB of 58 to 286 KB).
Across a major version the APIs change, so the NMF JARs are carried almost whole.
The unchanged JARs are still copied: from 5.1 to 6.0, `sqlite-jdbc` is 14.3 of the 16.5 MB.

## Open points

- Is the delta file a package of the existing `delta` type?
- Ground entry point: a plugin goal, a CLI command, or both?
- The name of the MC action, and the property that enables it.
