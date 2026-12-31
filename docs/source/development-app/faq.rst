===
FAQ
===

.. contents:: Table of contents
   :local:

How do I convert between Java primitives and MAL data types?
------------------------------------------------------------

The MAL data types live in ``org.ccsds.moims.mo.mal.structures``. The mapping is straightforward for
primitives:

============ ==============
Java         MAL
============ ==============
``boolean``  ``Boolean``
``byte``     ``Octet`` / ``UOctet``
``short``    ``Short`` / ``UShort``
``int``      ``Integer`` / ``UInteger``
``long``     ``Long`` / ``ULong``
``float``    ``Float``
``double``   ``Double``
``String``   ``String`` / ``Identifier``
``byte[]``   ``Blob``
============ ==============

The ``U*`` variants are unsigned; choose them when the value cannot be negative.

How do I drop the COM Archive database on startup?
--------------------------------------------------

The COM Archive is backed by a SQLite database in the NMF internal directory of the provider:
``~/.nmf-apps/<provider-name>/nmf-internal/comArchive_v6.db``. The version in the name follows the major
version of the NMF, so a new major version starts an archive of its own. Deleting the file before starting
the provider causes a fresh archive to be created.

How do I change the transport layer?
------------------------------------

The default MAL transport is ``maltcp`` over TCP/IP.
An app reads its transport from ``transport.properties``.
When an app is installed, the Supervisor generates this file in the app's directory,
unless the mission provides one for all the apps in ``etc/transport.properties``.
The Supervisor does not read this file; see :doc:`../development-mission/deployment` for how a mission sets its transport.

How do I add an external dependency to my app?
----------------------------------------------

Declare the dependency in the app's ``pom.xml`` as you would for any Maven project.
The ``nmf-package-maven-plugin`` creates a separate NMF Package of the type ``dependency`` for each one,
next to the package of the app in ``target/``.
Put them in the same folder on board as the package of the app: the Supervisor installs them with it.
A library is installed once and shared across apps (see :doc:`../concepts/packages`).

How do I run an app under a debugger?
-------------------------------------

When using NetBeans or Eclipse, start the app's main class through the IDE's run configuration with the
correct working directory and VM options (specifically ``-Desa.mo.nmf.centralDirectoryURI=...``). See the
Tooling section for IDE setup.

For attach-mode debugging of an app launched by the Supervisor, the Supervisor's start scripts can be modified
to include the standard JVM debug agent arguments.

Where do my app's logs go?
--------------------------

App stdout is captured by the Supervisor and republished through ``AppsLauncher.monitorExecution``. The CTT's
Apps Launcher Service tab displays this stream in real time. See :doc:`logging` for verbosity configuration.

How do I make a parameter periodic?
-----------------------------------

Enable the reporting and set a non-zero report interval: ``reportingEnabled`` and ``reportInterval`` of the
``ParameterDefinition`` (listener API), or ``reportingEnabled`` and ``reportIntervalSeconds`` of the ``@Parameter``
annotation (annotation API). The framework will then poll the parameter and
publish updates at that interval.

How to gracefully shut down my App?
------------------------------------

Register a ``CloseAppListener`` via ``connector.setCloseAppListener(...)`` before the connector
finishes initialising. The listener's ``onClose()`` callback is invoked when the Supervisor sends a graceful
stop request, giving the app a chance to flush state, release resources, or persist data before the process is
terminated.

.. code-block:: java

   connector.setCloseAppListener(() -> {
       // flush state, close files, etc.
       return true;  // everything was closed successfully
   });
   connector.init(mcAdapter);

If no listener is registered the Supervisor will still stop the app, but without any app-side cleanup.
