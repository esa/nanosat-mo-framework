========
CLI Tool
========

.. contents:: Table of contents
   :local:

The NMF CLI Tool is a command-line consumer for headless interaction with the COM Archive, MC services,
Platform services, and Software Management services. It complements the GUI :doc:`ctt` for scripting,
automation, and quick one-off queries.

The CLI is delivered with the SDK as ``run_CLI.sh`` in the ``sdk/sdk-playground-environment/`` directory.
Run it from that directory:

.. code-block:: bash

   cd sdk/sdk-playground-environment
   ./run_CLI.sh <category> <command> [options]

The script configures the classpath and invokes the ``esa.mo.nmf.clitool.CLITool`` main class.

Command categories
------------------

The CLI groups commands by service area:

- **archive** — query and back up a local or remote COM Archive.
- **log** — list apps with archived logs; export an app's logs to a file.
- **parameter** — subscribe to live updates, set values, enable/disable reporting, list definitions, and dump
  historical samples from the archive.
- **aggregation** — subscribe to live updates, enable/disable reporting.
- **action** — list available actions, trigger them with optional arguments, and list past executions.
- **software-management** — find, install, uninstall, and update NMF packages on a remote provider.
  ``install`` and ``update`` accept ``--sha256 <checksum>``,
  the SHA-256 of the package file computed on ground, which the package file on board must match
  (see :doc:`../concepts/packages`).
- **gps** — retrieve NMEA sentences from a remote GPS provider.
- **adcs** — query the ADCS provider's status.
- **camera** — request an image from a remote Camera provider.
- **apps-launcher** — subscribe to apps' stdout, run, stop, and kill apps remotely.
  It names an App by the name in its package metadata, such as ``hello-world``,
  while ``software-management`` names the package file, such as ``hello-world-5.1.nmfpack``;
  ``software-management findPackage`` shows the App name of each file.
- **heartbeat** — subscribe to a provider's heartbeat.

Commands connect to a running provider in **remote** mode (``-r <providerURI>``).
The commands that read the COM Archive also have a **local** mode (``-l <database>``), for a SQLite COM Archive file.

Examples
--------

Dump a local COM Archive to JSON:

.. code-block:: bash

   ./run_CLI.sh archive dump \
       -l ~/.nmf-apps/nanosat-mo-supervisor/nmf-internal/comArchive_v6.db dump.json

Subscribe to a remote app's stdout:

.. code-block:: bash

   ./run_CLI.sh apps-launcher subscribe \
       -r maltcp://host:port/nanosat-mo-supervisor-Directory my-app

Trigger an action on a remote provider:

.. code-block:: bash

   ./run_CLI.sh action trigger \
       -r maltcp://host:port/provider-Directory MyAction

Take a picture from a remote Camera provider:

.. code-block:: bash

   ./run_CLI.sh camera take-picture \
       -r maltcp://host:port/camera-Directory \
       --resolution 1920x1080 --exposure 0.2 \
       --gain-red 1.0 --gain-green 1.0 --gain-blue 1.0 \
       --output capture

Each command exposes a ``-h`` / ``--help`` flag that prints its full option set. The CLI is the right tool for
shell scripts, scheduled jobs, and any operation where opening the CTT is impractical.
