============================
On-board Filesystem Layout
============================

.. contents:: Table of contents
   :local:

The NMF expects a specific directory structure on the spacecraft's file system. The ``nmf-linux-maven-plugin``
generates this layout automatically from the mission's Maven project, including the NMF Bootloader
(``start_supervisor.sh``) and its ``bootloader/`` domain. When the ``linux-userspace`` apps isolation mode
is selected it also produces a ``setup_linux_userspace.sh`` provisioning script for the initial hardware
deployment.

Standard directory layout
--------------------------

After generation the output tree looks like::

    space-filesystem/
    └── nanosat-mo-framework/
        ├── apps/                    ← Installed NMF Apps, one subdirectory per app
        ├── bootloader/              ← software baseline files + bootloader config and state
        ├── drivers/                 ← native driver binaries for Platform services
        ├── etc/                     ← configuration files (logging.properties, …)
        ├── jars-nmf/                ← NMF Core and MO service jars (+ SHA256SUMS per version)
        ├── jars-mission/            ← mission-specific jars (+ SHA256SUMS per version)
        ├── jars-shared-libraries/   ← dependency-type NMF Packages shared by apps
        ├── java/                    ← bundled JRE installations
        ├── logs/                    ← Logs of the Bootloader, the Supervisor and all NMF Apps
        ├── packages/                ← NMF Packages (.nmfpack), with the factory packages (see below)
        └── public/                  ← arbitrary shared resources

The constants for each directory name live in ``esa.mo.nmf.environment.Deployment``; helper getters such as
``Deployment.getAppsDir()`` and ``Deployment.getDriversDir()`` return absolute paths in the NMF directory.

The Supervisor startup script — the NMF Bootloader, see the
:doc:`../background/bootloader-specification` — is placed at the root of the output.

Classpath directories
---------------------

The Supervisor and the apps run from different classpaths, so the jar directories are not interchangeable.

.. list-table::
   :header-rows: 1
   :widths: 40 30 30

   * - Directory
     - Supervisor classpath
     - App classpath
   * - ``jars-nmf/<version>``
     - yes
     - yes
   * - ``jars-mission/<version>``
     - yes
     - no
   * - ``jars-shared-libraries/``
     - no
     - yes

The Supervisor reads ``jars-nmf`` and ``jars-mission``; an app reads ``jars-nmf`` and ``jars-shared-libraries``.
``jars-nmf`` is the only directory shared by both.
An app never has ``jars-mission`` on its classpath, so a library that an app depends on is installed into ``jars-shared-libraries`` as a ``dependency``-type package, even when the Supervisor already ships the same library in ``jars-mission``.

A library used by both the Supervisor and an app therefore appears in both ``jars-mission`` and ``jars-shared-libraries``.
This is expected, not a misconfiguration: the Supervisor does not read ``jars-shared-libraries`` and apps do not read ``jars-mission``, which keeps the mission baseline self-contained and the apps independent of the mission's internals.

The factory packages
--------------------

``generate-filesystem`` installs the two versioned directories above from two NMF Packages, which it also keeps in the ``packages`` folder:

- The NMF, as a package of type ``nmf``.
  This is the official package of the version, ``int.esa.nmf.core:nmf-core-package``, taken from the Maven repository.
  If the project has other jars, for example because it overrides the version of a library, the package is made from the jars of the project, and the goal logs a warning.
- The mission software, as a package of type ``mission``.
  Its name is set with ``missionPackageName``, and is the ``artifactId`` of the project by default.

They are the factory version: ``findPackage`` lists them as installed, and they cannot be replaced or uninstalled on-board.
A later version of them can be generated on-board from a delta, because the package that the delta was made from is there (see :doc:`supervisor`).
A mission that needs the space can delete the two files from ``packages``; a delta then uses the files that were installed from them.

Delivering a new baseline
-------------------------

The two versioned directories above, ``jars-nmf/<version>`` and ``jars-mission/<version>``, are the
components of a software baseline that can be replaced in flight. Each is delivered as an NMF Package
of its own, so that an upgrade arrives through the Package Management service instead of being
assembled by hand on the spacecraft:

.. list-table::
   :header-rows: 1
   :widths: 14 26 60

   * - Type
     - Goal
     - What it publishes
   * - ``nmf``
     - ``generate-nmf-core-package``
     - the package with the framework jars of ``jars-nmf/<version>``
   * - ``mission``
     - ``generate-mission-package``
     - the package with the mission jars of ``jars-mission/<version>``

Both goals belong to the ``nmf-package-maven-plugin``.
They publish the same files that the ``generate-filesystem`` goal of the ``nmf-linux-maven-plugin`` put in the ``packages`` folder, so ground and the spacecraft have identical packages.
Declare the ``nmf-package-maven-plugin`` after the ``nmf-linux-maven-plugin``, in the same profile, so that they run after it.

Installing such a package stages the new baseline **beside** the one in use, under its own version
directory, and does not activate it: the version that is running stays where it is and remains
bootable. Activation is a separate and deliberate step on-board, the ``bootloader.set-primary-baseline``
action.

A version stays on board until ground uninstalls it, which frees its space.
A version that is in use cannot be uninstalled (see :doc:`../concepts/packages`).
After an upgrade, the old version is the one of the secondary baseline until the bootloader has confirmed the new one, and can only be uninstalled after that.

The two versions move independently. The bootloader reads ``nmf-version`` and ``mission-version`` from
the baseline and builds the classpath from both, mission first, so a mission can be upgraded without
the framework underneath it moving, and the other way about.

Maven plugin configuration
---------------------------

The filesystem is generated by the ``nmf-linux-maven-plugin``, configured in the mission's filesystem
submodule. Its goals and settings — ``supervisorMainClass``, ``appsIsolation``, ``accessControl`` and the
rest — are documented in :doc:`nmf-linux-maven-plugin`.

``setup_linux_userspace.sh``
-----------------------------

When the ``linux-userspace`` apps isolation mode is selected, the generated ``setup_linux_userspace.sh``
script provisions the Linux users and groups of that mode and locks the ``bootloader/`` domain (the
factory baseline file becomes root-owned and read-only).
It creates the Supervisor's ``nmf-admin`` account locked, with no password,
and allows it, through ``sudo``, only the root-owned app account helper and ``su`` to an app's user
(see :doc:`app-isolation`).
It is executed once as root during initial
hardware bring-up. In the default ``none`` mode no provisioning script is generated.

Mission project structure
--------------------------

The existing missions are the working references for how to lay out a mission Maven project:
:doc:`../specific-missions/ops-sat` and :doc:`../specific-missions/phi-sat-2` for complete integrations, and
the barebone mission (see `Barebone reference`_ below) as the simplest starting point.

Running as a service
---------------------

The bootloader performs one boot attempt per invocation: on a failed attempt it records the fallback
state and exits non-zero, and the *next* invocation applies the fallback ladder. The restart loop belongs
to the service manager. A minimal systemd unit:

.. code-block:: ini

    [Unit]
    Description=NanoSat MO Framework Supervisor

    [Service]
    ExecStart=/nanosat-mo-framework/start_supervisor.sh
    Restart=always
    RestartSec=5

    [Install]
    WantedBy=multi-user.target

Stopping the service stops the NMF: the bootloader traps the termination signal and shuts the Supervisor
JVM down with it.

Barebone reference
-------------------

The ``nmf-mission-barebone/barebone-space-filesystem`` module is the simplest working example of a filesystem
module. Its ``pom.xml`` demonstrates the profile structure and the minimal dependency set required to produce
a valid NMF filesystem layout.
