==================================
Implementing the NMF Supervisor
==================================

.. contents:: Table of contents
   :local:

The ``NanoSatMOSupervisor`` abstract class in ``core/nmf-core`` is the base for every mission-specific
Supervisor. It handles all the generic NMF machinery — COM services, MC services, Heartbeat, Apps Launcher,
Package Management, Command Executor, and the Central Directory service. The mission subclass supplies only
what is unique to its hardware: the Platform service adapters.

The ``init`` method
-------------------

The standard entry point is::

    public void init(MonitorAndControlNMFAdapter mcAdapter,
                     PlatformServicesConsumer platformServices)

It uses the default Package Management backend, which installs the packages of the ``packages/`` directory.
Another ``init`` takes a ``PMBackend`` as third argument, for a mission with its own backend.

Most missions call through to this from a one-argument override::

    @Override
    public void init(MonitorAndControlNMFAdapter mcAdapter) {
        init(mcAdapter, new PlatformServicesConsumer());
    }

The mission adapter is optional: pass ``null`` when the mission has nothing to add to the `Default MC set`_.
``nmf-core`` bundles two ready-to-use adapters for common Platform services, so that every spacecraft with that hardware offers ground the same parameters and actions:

- ``GPSMCAdapter``: the ``gps.latitude``, ``gps.longitude`` and ``gps.number-of-satellites-in-view`` parameters.
- ``ADCSMCAdapter``: the ``adcs.attitude-quat.*``, ``adcs.attitude-monitoring-interval`` and ``magnetometer.field.*`` parameters, and the ``adcs.mode.*`` actions.
  Call its ``startAdcsAttitudeMonitoring()`` after ``init`` to have the ADCS push the attitude.

A mission passes the adapters of the services it provides, combined in a ``CompositeMCAdapter`` when there are several, as the Orekit simulator does:

.. code-block:: java

    ADCSMCAdapter adcsAdapter = new ADCSMCAdapter(supervisor);
    supervisor.init(new CompositeMCAdapter(List.of(new GPSMCAdapter(supervisor), adcsAdapter)));
    adcsAdapter.startAdcsAttitudeMonitoring();

The ``initPlatformServices`` hook
----------------------------------

``NanoSatMOSupervisor`` calls this abstract method once the COM stack is up, before returning from ``init``::

    public abstract void initPlatformServices(COMServicesProvider comServices);

This is where the mission instantiates and initialises its platform services provider. The pattern used by the
simulator is:

.. code-block:: java

    @Override
    public void initPlatformServices(COMServicesProvider comServices) {
        // 1. Create and initialise the provider side (hardware adapters)
        PlatformServicesProviderInterface provider = new MyMissionPlatformProvider();
        provider.init(comServices);

        // 2. Connect the Supervisor's own consumer to the services
        ConnectionConsumer conn = new ConnectionConsumer();
        conn.setServicesDetails(ConnectionProvider.getGlobalProvidersDetailsPrimary());
        super.getPlatformServices().init(conn, null);
    }

The loopback lets the Supervisor consume its own Platform services, for example from its MC adapters.
Each NMF App connects to the same services through its own ``NanoSatMOConnectorImpl``.

Minimal mission: Barebone Supervisor
--------------------------------------

The ``nmf-mission-barebone`` module contains the simplest possible mission — one that deliberately omits all
Platform services:

.. code-block:: java

    public class BareboneSupervisorImpl extends NanoSatMOSupervisor {

        public static void main(final String[] args) throws Exception {
            // No mission adapter: the default MC set is all this mission exposes
            BareboneSupervisorImpl supervisor = new BareboneSupervisorImpl();
            supervisor.init(null);
        }

        @Override
        public void init(MonitorAndControlNMFAdapter mcAdapter) {
            init(mcAdapter, new PlatformServicesConsumer());
        }

        @Override
        public void initPlatformServices(COMServicesProvider comServices) {
            // No platform services — apps cannot access hardware
        }
    }

This is a valid, runnable Supervisor. Apps deployed on top of it can use MC services (Parameters, Actions,
Alerts, Aggregations), but asking for a Platform service, for example with
``connector.getPlatformServices().getGPSService()``, throws an ``IOException``.

Default MC set
--------------

Every NMF Supervisor exposes a **default set** of Monitor & Control parameters and actions, present
regardless of the mission. This is a contract: ground tooling and cross-mission software can rely on these
existing on any Supervisor. The mission's own ``MonitorAndControlNMFAdapter`` is composed *on top* of the
default set — both coexist.

The composition is transparent: ``NanoSatMOSupervisor.init`` wraps the mission adapter together with the
default adapters (from ``DefaultSupervisorAdapters``) in a ``CompositeMCAdapter``, which the MC services see
as a single listener and which forwards each callback to its children. Missions write their adapter as
usual; nothing extra is required, and the default set appears even when no mission adapter is supplied.

The current default parameters (all read-only) are:

.. list-table::
   :header-rows: 1
   :widths: 30 70

   * - Parameter
     - Meaning
   * - ``nmf.version``
     - The version of the NMF framework the Supervisor runs.
   * - ``nmf.uptime``
     - The uptime of the Supervisor process, in seconds.
   * - ``os.version``
     - The version of the operating system (``uname -a`` on Linux).
   * - ``memory.ram.*``, ``memory.swap.*``
     - Host RAM and swap totals, usage and percentages.
   * - ``bootloader.{primary,secondary,factory}.{nmf-version,mission-version,java,main-class}``
     - The fields of the three software baseline files the NMF Bootloader selects between.
   * - ``bootloader.rung``, ``bootloader.failed-attempts``
     - The fallback ladder rung the bootloader will boot next, and the failed-attempt count for it.

The memory parameters are sourced from Linux ``/proc``; values unavailable on the host default
to zero. The ``bootloader.*`` parameters are read live from the ``bootloader/`` domain (the baseline files
and runtime state) that the bootloader itself consumes; see the :doc:`/background/bootloader-specification`.

The default set also has the ``clock.set-time-using-delta-milliseconds(delta)`` action, which shifts the on-board clock by ``delta`` milliseconds.
It comes from the ``ClockMCAdapter``.
The Supervisor offers it only when the mission provides the executable ``drivers/set-clock``,
which does the work, so that no Supervisor offers an action it cannot perform.
See :ref:`setting-the-clock` for what ``set-clock`` must do.

The ``package.generate-from-delta(delta)`` action (beta) generates a new NMF Package from an old one that is on board, so that only the differences are uploaded.
Its argument is the file name of the delta in the ``packages`` folder, and the new package is written to the same folder.
If the new package is there already, the action fails, unless it has a ``-SNAPSHOT`` version, which is replaced.
It does not install the package: that is done with the Package Management service, as for any other package.
The action comes from the ``PackageMCAdapter``.
The delta is generated on ground with the goal ``generate-delta-package`` of the ``nmf-package-maven-plugin``.
Its option ``effort`` is ``normal`` by default.
With ``high``, the delta is smaller, but the Supervisor needs several times longer and more memory to generate the package.
If there is not enough memory, the action fails or takes far too long.
The packages on board stay as they are.

Bootloader baseline commanding
~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

The bootloader parameters are read-only; the **primary** baseline is commanded through an action instead,
so the request can be validated before acceptance and its progress reported:

- ``bootloader.set-primary-baseline(nmf-version, mission-version, java, main-class)`` — sets the baseline the
  bootloader boots next. The action validates, as reported stages, that the requested framework and mission
  versions are installed and pass their ``SHA256SUMS`` integrity tests and that the Java runtime executes;
  any failure rejects the whole command and leaves the baseline file untouched. It writes only the
  **primary** baseline.
- ``bootloader.restart()`` — restarts the Supervisor. It acknowledges, then exits with the restart code,
  which the bootloader recognises to re-boot from the current primary baseline. It is generic: applying a
  newly activated baseline is one use (``bootloader.set-primary-baseline`` then ``restart``), but the restart carries no
  update-specific logic.

The **secondary** baseline is not operator-settable — it is written only by the NMF itself. The bootloader
*promotes* the running baseline into the secondary on each confirmed boot, so the secondary is always the
last known-good baseline (rather than the previously commanded primary, which may never have booted). The
**factory** baseline is immutable in flight. A rollback to the secondary is therefore performed by calling
``bootloader.set-primary-baseline`` with the secondary baseline's field values.

Default parameter and action names follow a **dotted hierarchy** (``domain.group.leaf``), lowercase
segments — for example ``nmf.version`` or ``bootloader.primary.nmf-version``. A default capability is added
by writing a small name-based adapter and registering it in ``DefaultSupervisorAdapters.create()``; it then
appears on every Supervisor automatically.
An adapter composed in a ``CompositeMCAdapter`` must return ``false`` from ``onSetValue`` for a parameter it does not own, and throw ``ActionNotFoundException`` for an action it does not own, so that the next adapter gets it.

``main`` class and startup script
------------------------------------

The Supervisor's ``main`` class must be passed to the ``nmf-linux-maven-plugin`` as the
``supervisorMainClass`` parameter (see :doc:`filesystem`). The plugin generates a startup script that invokes
the class by name.

Preventing root execution
--------------------------

``NanoSatMOSupervisor.init`` throws a ``RuntimeException`` if the JVM user is ``root``. This is intentional —
running the Supervisor as root on a spacecraft is a security risk. The deployment must create a dedicated
non-root user and launch the Supervisor under that account.
