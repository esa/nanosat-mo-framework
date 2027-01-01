## NanoSat MO Framework - Mission - Simulator - Lite

This project contains a Supervisor with a simple spacecraft simulator.
The simulator calculates the orbit analytically, with the Earth and the spacecraft as the only two bodies.
It does not need the Orekit library or its data.

Of the Platform services, only the GPS service is available.
For the other services, or if an App needs the attitude, the magnetic field or the direction to the Sun,
use `nmf-mission-simulator-orekit`.

### Celestia

The simulator can show the spacecraft in [Celestia](../celestia), a 3D viewer of space.
Start Celestia with `celestia/run.sh`, and set these environment variables for the Supervisor:

```
CELESTIA=true              # turns the connection on (default: false)
CELESTIA_HOST=127.0.0.1    # the machine that Celestia runs on
CELESTIA_PORT=5909         # the port that Celestia listens on
SPACECRAFT_NAME=cubesat    # the name that Celestia shows
```

The values of the last three variables are the default values.

The simulator sends the position and the velocity, but no attitude.
The spacecraft therefore has a fixed orientation in Celestia.
