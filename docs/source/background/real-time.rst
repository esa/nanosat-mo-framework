====================
Real-Time Processing
====================

.. contents:: Table of contents
   :local:

The NMF is not a real-time framework.
Code with hard real-time requirements must run outside the Apps and the Supervisor, which should only command and monitor it.

A task is *hard real-time* if missing a deadline is a system failure, and *soft real-time* if a late result is degraded but still usable.

Why the NMF is not real-time
----------------------------

The Supervisor and the Apps are Java processes, typically running on a general-purpose Linux system.
Their execution time is not deterministic, for several reasons:

- **Garbage collection** pauses the application threads.
- **Just-in-time compilation** makes code run slower until the JVM has optimised it.
- **Linux scheduling** can preempt a process at any time in favour of another.
- **Inter-process communication** adds a variable latency to every MO service call.

These delays are usually short, but they have no guaranteed upper bound.
JVM tuning, such as selecting a low-pause garbage collector, reduces them but does not bound them.
At best, it achieves soft real-time behaviour.

Partitioning the system
-----------------------

Decide where each function runs according to its timing requirements:

.. list-table::
   :header-rows: 1
   :widths: 25 40 35

   * - Timing requirement
     - Examples
     - Where to run it
   * - Hard real-time
     - Control loops, pulse generation, detector readout
     - Outside the Apps and the Supervisor
   * - Soft real-time
     - Periodic sampling, housekeeping telemetry
     - App or Supervisor
   * - None
     - Image processing, planning, AI inference
     - App

Where to run real-time code
---------------------------

There are four main options, listed roughly from the strongest timing guarantees to the weakest:

1. **Dedicated controller**: the device itself or a microcontroller runs the control loop.
   The App or the Supervisor sends setpoints and reads back the status.
2. **FPGA**: suited to high data rates and cycle-accurate timing.
   Apps can load modules at runtime through the *FPGA* service.
3. **Hypervisor partition**: runs an RTOS or bare-metal code in its own time and memory partition, isolated from Linux.
   Apps can start and stop software images through the *SoftwareImages* service.
4. **Native Linux process**: runs with a real-time scheduling policy on a kernel with ``PREEMPT_RT``.
   This is the easiest option to integrate.

.. warning::

   A native Linux process shares the CPU, the memory and the kernel with the rest of the system, so its timing cannot be fully guaranteed.
   Measure its worst-case latency on the target hardware under full load, and do not use it for safety-critical functions.

For example, attitude control follows the first option.
An App requests a pointing mode through the *AutonomousADCS* service, while the control loop runs in the ADCS itself.
A delay in the App, or even a crash, does not affect the loop.

The *FPGA* and *SoftwareImages* services are described in :doc:`../development-app/platform-services`.
To integrate mission hardware, see :doc:`../development-mission/platform-services`.

Interface design
----------------

The interface between the NMF and the real-time code should follow two rules:

- **The real-time code must not block on the NMF.**
  If a command arrives late or not at all, the real-time code must continue autonomously or enter a safe state.
- **The real-time code must timestamp and buffer its own data.**
  Delays in the App then affect only when the data is read, not its accuracy.
  Size the buffer for the longest expected delay, and report any overflow.
