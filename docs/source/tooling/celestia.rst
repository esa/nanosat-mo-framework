========
Celestia
========

.. contents:: Table of contents
   :local:

`Celestia <https://celestiaproject.space/>`_ is a 3D viewer of space.
The SDK uses it to show the spacecraft that the :doc:`simulator` is flying, on its orbit around the Earth and in its current attitude.

.. figure:: ../images/cubesat-iberia.png
   :alt: The simulated CubeSat over the Atlantic, near the Iberian Peninsula, rendered in Celestia

   The simulated spacecraft flying over the Atlantic, near the Iberian Peninsula.

Requirements
------------

Celestia runs in a container, so it does not have to be installed.
It needs Docker and a desktop with an X display.

Running it
----------

From ``sdk/sdk-playground-environment``, start the Supervisor with simulator, and then Celestia in another terminal:

.. code-block:: bash

   ./run_Supervisor.sh
   ./run_Celestia.sh

The first run builds the container image, which takes a few minutes.
Celestia then opens looking at the spacecraft.

Either of the two can be started first, and stopped and restarted while the other keeps running:
the simulator tries to connect to Celestia every three seconds.

``run_Celestia.sh`` accepts these options:

- ``--fullscreen`` takes over the whole screen.
- ``--windowed`` opens a small window. By default, the window has the size of the desktop.
- ``--rebuild`` builds the container image again first.

Configuration
-------------

The connection is on by default.
It is set in the ``_SIMULATOR-header.txt`` file of the simulator (see :doc:`simulator`):

.. code-block:: properties

   orekit=true
   celestia=true
   celestiaHost=127.0.0.1
   celestiaPort=5909

- ``orekit`` must be ``true``: without the Orekit propagator, there is no position to show.
- ``celestiaHost`` is the machine that Celestia runs on.
- ``celestiaPort`` is the port that Celestia listens on. To use another one, also set the ``CELESTIA_PORT`` environment variable for ``run_Celestia.sh``.

With the lite simulator
-----------------------

The lite simulator (``nmf-mission-simulator-lite``) can also show its spacecraft in Celestia.
There, the connection is off by default, and it is set in the environment of the Supervisor:

.. code-block:: bash

   CELESTIA=true              # off by default
   CELESTIA_HOST=127.0.0.1    # the machine that Celestia runs on
   CELESTIA_PORT=5909         # the port that Celestia listens on
   SPACECRAFT_NAME=cubesat    # the name shown in Celestia

The lite simulator has no attitude, so the spacecraft follows its orbit with a fixed orientation.

More information
----------------

The ``celestia/README.md`` file of the repository describes the protocol between the simulator and Celestia,
the files of the add-on, and how to work on it without a simulator.
