============
NMF Packages
============

.. contents:: Table of contents
   :local:

An **NMF Package** is the deployment unit used to distribute software to a spacecraft. It is a ZIP archive
with the ``.nmfpack`` extension that bundles an app's JAR (or an NMF update) together with the metadata
required by the Supervisor's ``PackageManagement`` service to install and verify it.

Package types
-------------

Six package types are supported, distinguished by the ``info.type`` field in the package metadata:

- ``app`` — an NMF App. The package contains the app's JAR, any additional libraries, and resources required
  at runtime.
- ``dependency`` — a shared library, installed once and shared by multiple apps.
- ``java`` — a Java runtime update.
- ``mission`` — an update to the mission-specific NMF layer.
- ``nmf`` — an update to the NMF Core itself.
- ``delta`` — what changed between two versions of a package (beta).
  The Supervisor generates the new package from it and from the old one, with the action ``package.generate-from-delta``.
  The new package is then installed as any other package; the delta itself is never installed.

Most users will only create ``app`` packages. The other types are used for system maintenance.

Package structure
-----------------

A package is a ZIP archive whose entries are placed under deployment directories that match where the files
will land once installed:

============================== =================================================
Package type                   In-archive directory
============================== =================================================
``app``                        ``apps/<package-name>/...``
``dependency``                 ``jars-shared-libraries/...``
``java``                       ``java/...``
``nmf``                        ``jars-nmf/<version>/...``
``mission``                    ``jars-mission/<version>/...``
============================== =================================================

A ``dependency`` package installs into ``jars-shared-libraries``, which is on the app classpath but not the Supervisor's.
See :doc:`../development-mission/filesystem` for how the jar directories map to the Supervisor and app classpaths, and why a library used by both is present in two of them.

Every package also contains a ``package-metadata.properties`` file at the archive root.
It declares the package name, version, type, creation timestamp, metadata schema version,
and one entry per included file with its installed path and SHA-256 checksum:

.. code-block:: properties

   info.name=my-app
   info.version=1.0.0
   info.type=app
   info.creation-timestamp=2026-05-16 10\:00\:00.000
   info.metadata-version=6
   zipped.file.count=2
   zipped.file.path.0=apps/my-app/my-app-1.0.0.jar
   zipped.file.sha256.0=9f86d081884c7d65...
   zipped.file.path.1=apps/my-app/calibration-data/table.csv
   zipped.file.sha256.1=60303ae22b998861...

An ``app`` package also has ``pack.app.*`` entries, such as the main class and the heap sizes.
If the App needs libraries, two of them list the JARs and the SHA-256 of each one, in the same order:

.. code-block:: properties

   pack.app.dependencies=orekit-11.3.2.jar;hipparchus-core-2.3.jar
   pack.app.dependencies-sha256=2c26b46b68ffc68f...;fcde2b2edba56bf4...

The start script and the ``provider.properties`` file of an App are not in the package:
the Supervisor generates them when it installs the App.

The checksums are checked at install time,
so the Supervisor installs only the files that the metadata lists, unchanged.
They do not prove who made the package: whoever makes a package also writes its metadata.

Packages written before metadata version 6 list a CRC-32 per file (``zipped.file.crc.<n>``) instead.
They are still accepted and checked by their CRC-32,
which catches accidental corruption but not a deliberate change.

Package lifecycle
-----------------

.. mermaid::

    flowchart LR
        Build[Build<br/>Maven plugin]
        Dist[Distribute<br/>.nmfpack file]
        Install[Install<br/>PackageManagement]
        Run[Run<br/>AppsLauncher]
        Uninstall[Uninstall<br/>PackageManagement]
        Build --> Dist --> Install --> Run
        Run --> Uninstall

**Build.** Packages are produced by the ``nmf-package-maven-plugin`` during the app's Maven build. See the App
Development Guide for plugin configuration.

**Distribute.** The resulting ``<name>-<version>.nmfpack`` file is delivered to the spacecraft through
whatever mission-specific distribution path applies (file uplink, ground network, etc.).

**Install.** The Supervisor's ``PackageManagement`` service handles installation.
It verifies the metadata file, checks each entry's SHA-256 against the value declared in metadata,
and extracts files to their target locations in the NMF directory.
A package whose files do not match is refused with the ``Integrity Check Failed`` error.
An install never replaces an installed App:
an App package with the name of an installed App is refused with the ``Package Installed`` error, whatever its version,
except the same SNAPSHOT version, which may be installed again over itself.
An installed App is replaced with ``update``.
An install or update can also carry the SHA-256 that the package file is expected to have
(see `Checking the package file against ground`_ below).

**Libraries of an App.** The libraries that an App needs are installed with it.
A library that is already installed needs no package.
For any other, its ``dependency`` package must be in the same folder as the package of the App.
All libraries are checked before anything on board is changed:

- Each one must have the SHA-256 that the package of the App lists.
- An installed library with another content is not replaced, except for a SNAPSHOT version.

The package of an App built with an earlier version of the ``nmf-package-maven-plugin`` does not list the SHA-256.
Its libraries must be installed first: request their packages before the one of the App, for example in the same request.

**Run.** Once installed, an app is started via ``AppsLauncher.runApp`` (see :doc:`lifecycle`).

**Package files and Apps.** The two services name what they work on differently.
Package Management works on the package files on board, by their file name, such as ``hello-world-5.1.nmfpack``:
``findPackage``, ``install``, ``update``, ``uninstall`` and ``checkPackageIntegrity`` take file names.
The Apps Launcher works on the installed Apps, by the name in the metadata of their package, such as ``hello-world``:
``listApp`` takes App names, and ``runApp``, ``stopApp`` and ``killApp`` take the App ids that ``listApp`` returns.
The two differ because an App can have a package file on board for each of its versions,
and a package file can also hold a dependency or a baseline instead of an App.
To go from one to the other, ``findPackage`` gives, for each package file, the name, version and type that its metadata holds,
in its ``contents`` field: for a package of type ``app``, that name is the App name that the Apps Launcher takes.

**Uninstall.** ``PackageManagement.uninstall`` removes the installed files and the package registration.
``update`` performs uninstall + install of another version of an App or a dependency in one step, newer, older or the same.
The baseline types (``nmf``, ``mission`` and ``java``) cannot be updated: a new version is installed beside the current one.
So several versions of them can be installed at the same time, and ``findPackage`` lists each one that is on board as installed.
Any of them can be uninstalled, unless it is in use: the factory version, the versions of the primary and of the secondary baseline, and the version that runs.
The request then fails with the ``Internal`` error, which says what uses the version.
Before any file is removed, the Supervisor stops the App of each requested package and checks that no process still runs it,
including one that the Apps Launcher did not start, such as a start script run by hand.
If one does, the request fails with the ``App Running`` error, which names the packages whose App is still running,
and no package of the request is changed.
The Supervisor never kills an App for an uninstall or an update: an App that does not close when asked has to be stopped or killed first.

Checking the package file against ground
----------------------------------------

The checksums inside a package only prove that its files are the ones its metadata lists:
whoever makes a package also writes its metadata.
To make sure that the Supervisor installs exactly the package file that was approved on ground,
the ``install`` and ``update`` requests carry, for each package file, the SHA-256 it is expected to have:

1. On ground, compute the SHA-256 of the ``.nmfpack`` file, for example with ``sha256sum``.
2. Send it with the request, for example ``software-management install <package> --sha256 <checksum>``
   with the CLI.
3. The Supervisor computes the SHA-256 of the package file it holds and refuses the request if they differ,
   with the ``Checksum Mismatch`` error.

The SHA-256 of an App's package also covers its libraries, because the package lists the SHA-256 of each one.

The ``checkPackageIntegrity`` operation returns the SHA-256 of a package file on board,
so that ground can also compare it before deciding to install.

The Consumer Test Tool works this way:
on install and update, it shows the SHA-256 of each package file on board
and asks the operator to confirm that it is the one of the package file approved on ground.
It sends the confirmed checksum with the request,
so that the Supervisor refuses a package file that changed since.
The confirmation protects only if the operator compares the two.

A checksum that is sent is always checked.
Whether one is *required* is chosen by the mission when it generates its filesystem,
with the ``requirePackageChecksum`` parameter of the ``nmf-linux-maven-plugin``:

.. code-block:: xml

   <configuration>
     <requirePackageChecksum>false</requirePackageChecksum>
   </configuration>

It is ``true`` by default, so that a request without a checksum is refused, with the same error.
A filesystem for development or simulation may set it to ``false``,
as the SDK playground environment and the testbeds do.
A Supervisor started without the setting, for example from an IDE, also requires a checksum.
The choice is recorded as ``require-package-checksum`` in ``bootloader/config.properties``,
which the bootloader passes to the Supervisor at startup.

The checksum protects the package file, not the request:
the requests that reach the Supervisor still have to be authenticated,
by the mission's link security or by access control.

Difference from a plain JAR
---------------------------

A bare JAR contains compiled classes and resources. An NMF Package adds:

- A **metadata descriptor** with versioning, type, and a SHA-256 checksum for each file.
- A **deployment layout** that places files in the correct directories (``apps/``, ``jars-shared-libraries/``,
  etc.) without manual filesystem operations.
- A **manifest of contents** that the Supervisor checks before installing the package.
- The ability to bundle **non-JAR artefacts** alongside the JAR — ML models, lookup tables, calibration data.

These features let ``PackageManagement`` install, update, and remove software on a spacecraft,
which a bare JAR cannot support.

References
----------

- :doc:`mo-architecture` — the ``PackageManagement`` service in the SM category.
- App Development Guide — how to configure the Maven plugin to produce a package for your app.
