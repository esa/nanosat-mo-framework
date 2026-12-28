==============================
Implementing Platform Services
==============================

.. contents:: Table of contents
   :local:

Platform services are the boundary between the NMF and the spacecraft's hardware. They translate MO service
calls into driver or bus commands and route back the responses from the sensor as MO responses. Every Platform service
the mission exposes must be integrated with a hardware adapter specific to that mission.

Services that load executable content onto a platform compute substrate (the FPGA fabric, hypervisor
partitions) are Platform services too — operating the substrate is a hardware boundary like any other —
while managing NMF Apps and NMF Packages belongs to Software Management.

Each Platform service has two contact points:

1. The **frontend** — an MO service callable by NMF Apps and Ground software (see the MO Platform
   services API).
2. The **backend** — a Java interface that the mission implements as a hardware-specific adapter,
   following the **Adapter** structural design pattern.

The Adapter pattern
-------------------

The NMF Platform services follow the **Adapter** structural design pattern. The NMF defines a set of MO
service interfaces that can be used to develop the adapters. An NMF Mission is responsible for the creation of
the specific adapters for its mission. This is achieved by creating the concrete *adapter* class that implements
the defined interfaces and glues to the real hardware underneath.

.. code-block:: text

    NMF App / Ground Tool
          |
          | MO service call (frontend) (e.g. getLastKnownPosition)
          v
    Generic Platform Provider  <-- NMF-provided, stable
          |
          | delegates to adapter interface (backend)
          v
    Mission Adapter  <-- mission-specific, implements hardware access
          |
          v
    Hardware / OS driver

The Platform service backend interfaces
---------------------------------------

Each Platform service has a Java adapter interface in
``core/nmf-core`` (package ``esa.mo.platform.impl.provider.gen``). The service itself calls
this interface for every incoming MO operation; the mission implements it to forward the call to real
hardware or a hardware abstraction layer.

The available adapter interfaces are:

.. list-table::
   :header-rows: 1
   :widths: 30 70

   * - Interface
     - Covers
   * - ``CameraAdapterInterface``
     - Image capture, snapshot streaming
   * - ``GPSAdapterInterface``
     - Position, velocity, time, NMEA sentences
   * - ``AutonomousADCSAdapterInterface``
     - Attitude determination, mode commands
   * - ``SoftwareDefinedRadioAdapterInterface``
     - SDR configuration, I/Q streaming
   * - ``OpticalDataReceiverAdapterInterface``
     - Optical downlink
   * - ``AIAdapterInterface``
     - On-board AI/ML inference
   * - ``PowerControlAdapterInterface``
     - Power line switching
   * - ``FPGAAdapterInterface``
     - Gateware module loading into FPGA partitions
   * - ``SoftwareImagesAdapterInterface``
     - Software image start/stop in hypervisor partitions

``PlatformServicesProviderInterface``
--------------------------------------

All adapters are collected by a single top-level interface::

    public interface PlatformServicesProviderInterface {
        void init(COMServicesProvider comServices) throws MALException;

        CameraInheritanceSkeleton                 getCameraService();
        GPSInheritanceSkeleton                    getGPSService();
        AutonomousADCSInheritanceSkeleton         getAutonomousADCSService();
        SoftwareDefinedRadioInheritanceSkeleton   getSoftwareDefinedRadioService();
        OpticalDataReceiverInheritanceSkeleton    getOpticalDataReceiverService();
        ArtificialIntelligenceInheritanceSkeleton getAIService();

        // null by default
        FPGAInheritanceSkeleton                   getFPGAService();
        SoftwareImagesInheritanceSkeleton         getSoftwareImagesService();
    }

A mission that only supports a subset of services returns ``null`` for those it does not implement.
The interface has no getter for the PowerControl service:
a mission that provides it creates and initialises its ``PowerControlProviderServiceImpl`` in its own provider.

The ``init`` method receives the ``COMServicesProvider`` so that the Platform services can store their COM
objects in the COM Archive, such as the NearbyPosition objects of the GPS service.

Implementing an adapter
-----------------------

Create a class that implements the relevant adapter interface. The simulator adapters in
``nmf-mission-simulator-orekit/`` are the reference implementations; they demonstrate the method contracts and are
useful as a starting point.

A minimal GPS adapter skeleton:

.. code-block:: java

    public class MyGPSAdapter implements GPSAdapterInterface {

        @Override
        public boolean isUnitAvailable() {
            return true;
        }

        @Override
        public Position getCurrentPosition() {
            // Query the hardware GPS receiver
            return new Position(latitude, longitude, altitude);
        }

        // ... implement remaining interface methods
    }

Integrating with hardware drivers
-----------------------------------

The adapter bridges the MO service to the actual hardware. The two practical approaches for reaching
hardware from a Java adapter are:

**Option 1 — CLI process call (recommended)**

The adapter invokes a compiled native binary (a driver CLI tool or daemon) via a process call. This is
the simplest integration path and avoids any Java/native coupling. The binary lives in the
``drivers/`` directory (see `The drivers directory`_ below).

Two sub-variants are common:

- **Per-call mode** — the adapter spawns the binary on every service invocation and reads its standard
  output. Simpler to implement and debug; suitable for low-frequency operations such as a GPS fix
  request or a camera snapshot. Disadvantage: the process is spawned on every call.

- **Daemon mode** — the driver binary starts once at boot (or when the adapter is initialised) and
  listens on a local socket, pipe, or shared-memory channel. The adapter sends a request and reads the
  response. This is efficient for high-frequency services such as ADCS telemetry.

A per-call example:

.. code-block:: java

    @Override
    public String getNMEASentence(String identifier) throws IOException {
        Process p = new ProcessBuilder(
                Deployment.getDriversDir() + "/gps-driver", "--get-sentence", identifier).start();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream()))) {
            return reader.readLine();
        }
    }

**Option 2 — JNI (not recommended)**

A Java Native Interface binding can call a shared library (.so) directly from the adapter. This
approach is tightly coupled: the adapter must be compiled and linked against the driver library, the
JVM and the native code share the same process address space (a crash in the driver brings down the
entire Supervisor), and cross-compilation for the target OBC adds significant build complexity.

JNI is feasible when the hardware vendor supplies only a C/C++ SDK with no CLI equivalent, but in
practice the CLI approach is simpler, safer, and easier to test on a development machine.

The drivers directory
----------------------

The ``drivers/`` directory in the NMF directory holds the mission's driver executables.
Its path is available at runtime via ``Deployment.getDriversDir()``.
The ``nmf-linux-maven-plugin`` creates it only in the linux-userspace isolation mode, for ``set-clock`` (see below);
a mission adds it otherwise.

This directory is the conventional home for compiled driver binaries, shell wrappers, and any supporting
data files (calibration tables, device configuration files) that are specific to the platform hardware.
Driver binaries placed here are available to all adapters without the need to hard-code absolute paths.

.. code-block:: text

    nanosat-mo-framework/
    ├── drivers/           ← native driver binaries and support files
    │   ├── gps-driver
    │   ├── adcs-daemon
    │   └── camera-driver
    ├── apps/
    ├── jars-nmf/
    └── ...

The Supervisor runs the drivers as its own user, which owns the NMF directory.
A driver that needs root must therefore not be given root rights itself:
whoever controls the Supervisor could replace the file and run anything as root.
It calls a root-owned helper outside the NMF directory through ``sudo`` instead, as ``set-clock`` does.

.. _setting-the-clock:

Setting the clock
~~~~~~~~~~~~~~~~~

The Supervisor's ``clock.set-time-using-delta-milliseconds`` action runs ``drivers/set-clock``.
It offers the action only when that file is an executable, so a mission that does not set its clock from the ground leaves the file out.

``set-clock`` gets one argument: the signed delta in milliseconds, which it adds to the current time when it runs.
It must end within 30 seconds, or the Supervisor kills it.
Its exit code tells the action what happened:

.. list-table::
   :header-rows: 1
   :widths: 10 90

   * - Code
     - Meaning
   * - ``0``
     - The clock was set.
   * - ``1``
     - The argument is not a valid delta.
   * - ``2``
     - The system time could not be set.
   * - ``3``
     - The system time was set, but the hardware clock could not be updated.

What it writes to its output and error streams goes into the failure message.

In the linux-userspace isolation mode, the plugin generates a ``set-clock`` that runs
``sudo -n /usr/local/sbin/nmf-set-clock "$@"``.
``setup_linux_userspace.sh`` installs that helper, owned by root, and allows it to ``nmf-admin`` in ``/etc/sudoers.d/nmf-admin``.
The helper accepts only an integer delta, sets the system time,
and checks it by reading the clock back.
It updates the hardware clock only if there is one (``/dev/rtc0`` or ``/dev/rtc``).
A mission whose time is kept elsewhere, for example by its on-board computer, replaces ``set-clock`` with one that commands it.
In the other isolation modes, nothing is generated.

Reference mission hardware adapters
------------------------------------

Concrete hardware adapters that have been written for past missions, as a starting point for new mission
work:

.. list-table::
   :header-rows: 1
   :widths: 25 40 35

   * - Service
     - Mission
     - Hardware / adapter
   * - Camera
     - OPS-SAT
     - BST IMS-100
   * - Camera
     - ɸ-Sat-2
     - Multispectral imager
   * - AutonomousADCS
     - OPS-SAT
     - **iADCS-100** (Berlin Space Technologies)
   * - AutonomousADCS
     - ɸ-Sat-2
     - In-house implementation
   * - SoftwareDefinedRadio
     - OPS-SAT
     - OPS-SAT SDR
   * - ArtificialIntelligence
     - ɸ-Sat-2
     - Intel Movidius VPU via ``AIMovidiusAdapter``

Adapter not available
----------------------

If a Platform service is not available on the target hardware, do not implement a stub that returns
dummy data — do not start the service, and return ``null`` from the relevant ``get*Service()`` method in the provider.
The service is then not listed in the Directory Service, and an app that asks its Connector for it gets an ``IOException``,
which is far more useful than silently returning NULL values.

Selecting the provider
----------------------

The mission's Supervisor creates its ``PlatformServicesProviderInterface`` implementation in ``initPlatformServices``
(see :doc:`supervisor`).
A mission writes one provider, puts its adapters behind it, and creates it there.
No property selects it: the ``nmf.platform.impl`` system property of earlier versions is no longer read.

Individual adapters used to be replaceable as well, by naming a class each in ``platformsim.properties``,
which the simulator's provider loaded by name while starting. That was for OPS-SAT, which ran this simulator
on the spacecraft and on the flatsat: the hardware that was really present answered for itself and the rest
was simulated. It was removed in 2026 and those keys are now ignored.

The reason is worth stating, since the same idea tends to come back. A class name in a configuration file is
resolved while the Supervisor starts, on a spacecraft, where nothing can be done about it going wrong; the
compiler cannot see it, the build cannot check it, and anything able to write that file chooses what gets
loaded. A provider that is created in the code and compiled against its adapters gives a mission the same
freedom with none of that. On phi-Sat-2 each adapter was simply compiled into the mission layer, and that is
the pattern to follow.

For documentation on each individual service's semantics, see
:doc:`../development-app/platform-services`.
